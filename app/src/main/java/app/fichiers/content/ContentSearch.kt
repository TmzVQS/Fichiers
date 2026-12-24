package app.fichiers.content

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.CancellationSignal
import android.os.PowerManager
import app.fichiers.FichiersApp
import app.fichiers.data.Volumes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Recherche dans le contenu des documents (facultative, éteinte au départ) : tient l'index à jour quand Fichiers est
 * ouvert ou que le téléphone est en charge, jamais autrement. Chaque fichier lu est enregistré aussitôt : une coupure
 * ne fait rien perdre, on reprend au suivant.
 */
class ContentSearch(private val app: FichiersApp) {

    data class Status(
        /** Analyse en cours. */
        val running: Boolean = false,
        /** Fichiers traités et à traiter lors de cette analyse. */
        val done: Int = 0,
        val total: Int = 0,
        val current: String? = null,
        /** Arrêtée pour ménager la batterie : reprend en charge. */
        val lowBattery: Boolean = false,
        /** Fichiers dont le texte est dans l'index, et taille de l'index (null : pas encore compté). */
        val indexed: Int? = null,
        val bytes: Long = 0,
    )

    private val store = app.store
    private val index = ContentIndex(app)
    private val reader = ReaderClient(app)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    @Volatile private var visible = false
    @Volatile private var job: ReadJob? = null
    private var work: Job? = null
    /** Dernière analyse lancée, même annulée : la suivante attend qu'elle ait tout rendu. */
    private var last: Job? = null
    /** Quelque chose a changé pendant l'analyse : un tour de plus à la fin. */
    @Volatile private var again = false
    @Volatile private var lastPass = 0L

    private val active get() = store.contentOn.value && !store.contentPaused.value

    // ------------------------------------------------------------------ Réglages

    fun setOn(on: Boolean) { store.setContentOn(on); if (on) store.setContentPaused(false); settingsChanged() }
    fun setPaused(paused: Boolean) { store.setContentPaused(paused); settingsChanged() }

    fun setFolders(folders: List<String>) {
        store.setContentFolders(folders)
        // Un dossier décoché quitte l'index tout de suite
        app.scope.launch(Dispatchers.IO) { tidy(); refresh() }
        settingsChanged()
    }

    /** Efface l'index et éteint la recherche dans le contenu. */
    fun erase() {
        store.setContentOn(false)
        settingsChanged()
        val before = last
        app.scope.launch(Dispatchers.IO) {
            // L'analyse en cours s'arrête d'abord : elle ne doit rien réécrire après
            before?.join()
            index.erase()
            _status.value = Status(indexed = 0)
        }
    }

    private fun settingsChanged() { stop(); schedule(); start(now = true) }

    // ------------------------------------------------------------------ Quand travailler

    fun onAppVisible() { visible = true; start(now = false) }

    fun onAppHidden() {
        visible = false
        if (job == null) stop()
        schedule()
    }

    /** Le téléphone est en charge : Android nous laisse travailler, appli fermée comprise. Faux : rien à faire. */
    internal fun onCharging(j: ReadJob): Boolean {
        if (!active) return false
        job = j
        start(now = true)
        return true
    }

    internal fun onUnplugged() { job = null; if (!visible) stop() }

    /** Rendez-vous donnés à Android : seulement en charge. */
    private fun schedule() {
        val js = app.getSystemService(JobScheduler::class.java) ?: return
        if (!active) { js.cancel(JOB_NEXT); js.cancel(JOB_REGULAR); return }
        val target = ComponentName(app, ReadJob::class.java)
        runCatching {
            // Régulier : les fichiers arrivés depuis, même si Fichiers n'est jamais ouvert
            if (js.getPendingJob(JOB_REGULAR) == null) js.schedule(JobInfo.Builder(JOB_REGULAR, target)
                .setRequiresCharging(true).setPeriodic(6 * 3600_000L).setPersisted(true).build())
            // Ce qui reste à lire maintenant : dès la prochaine charge
            if (_status.value.let { it.total > it.done } && js.getPendingJob(JOB_NEXT) == null) js.schedule(JobInfo.Builder(JOB_NEXT, target)
                .setRequiresCharging(true).setPersisted(true).build())
        }
    }

    /** Batterie faible, ou économie d'énergie : on attend la charge, même appli ouverte. */
    private fun sparing(): Boolean {
        val b = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        if (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) return false
        val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return level < 20 || app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }

    // ------------------------------------------------------------------ Analyse

    @Synchronized
    private fun stop() { work?.cancel(); work = null }

    /** Lance l'analyse, ou lui demande un tour de plus. [now] : sans attendre que l'écran d'accueil soit affiché. */
    @Synchronized
    private fun start(now: Boolean) {
        // Appli fermée, téléphone débranché : au prochain retour, sans attendre
        if (!visible && job == null) { if (now) lastPass = 0; return }
        if (work?.isActive == true) { again = true; return }
        // Retours rapprochés dans l'appli : pas un parcours des dossiers à chaque fois
        if (!now && System.currentTimeMillis() - lastPass < 2 * 60_000) return
        val before = last
        work = app.scope.launch(Dispatchers.IO) {
            before?.join()
            if (!now) delay(1500)
            try {
                do { again = false; pass() } while (!finished())
                lastPass = System.currentTimeMillis()
                job?.let { it.done(); job = null }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { job?.let { it.done(); job = null } } // disque plein… : on réessaiera
            finally {
                reader.close()
                _status.value = _status.value.copy(running = false, current = null)
            }
        }.also { last = it }
    }

    /** Vrai s'il n'y a rien eu de nouveau pendant le tour ; un changement qui arrive juste après lancera une autre analyse. */
    @Synchronized
    private fun finished(): Boolean = !again.also { if (!it) work = null }

    /** Retire de l'index ce qui n'existe plus ou n'a plus le droit d'y être. Renvoie ce qui reste. */
    private fun tidy(): Map<String, ContentIndex.Known> {
        val known = index.known()
        if (known.isEmpty()) return known
        val folders = store.contentFolders.value
        // Carte SD ou clé USB retirée : ses fichiers ne sont pas « supprimés », leur texte attend son retour
        val mounted = Volumes.list(app).map { it.root.path + "/" }
        val quiet = HashMap<String?, Boolean>()
        val gone = known.keys.filter { p ->
            if (!Scope.accepts(p, folders)) return@filter true
            if (mounted.none { p.startsWith(it) }) return@filter false
            val f = File(p)
            !f.exists() || quiet.getOrPut(f.parent) { Scope.quiet(f, folders) }
        }
        index.forget(gone)
        index.settle()
        return known - gone.toSet()
    }

    private suspend fun pass() {
        val context = currentCoroutineContext()
        val known = tidy()
        refresh()
        if (!active) return
        val todo = Scope.walk(store.contentFolders.value) { !context.isActive }.filter { f ->
            val k = known[f.path]
            k == null || k.size != f.size || k.modified != f.modified || (k.state == LOST && k.tries < MAX_TRIES)
        }
        context.ensureActive()
        _status.value = _status.value.copy(running = todo.isNotEmpty(), done = 0, total = todo.size, lowBattery = false)
        var counted = System.currentTimeMillis()
        for ((i, f) in todo.withIndex()) {
            context.ensureActive()
            if (sparing()) { _status.value = _status.value.copy(running = false, current = null, lowBattery = true); schedule(); return }
            _status.value = _status.value.copy(done = i, current = File(f.path).name)
            val tries = known[f.path]?.takeIf { it.size == f.size && it.modified == f.modified }?.tries ?: 0
            // Déplacé ou supprimé depuis le début du tour
            if (!File(f.path).exists()) continue
            val r = reader.read(File(f.path))
            context.ensureActive()
            when (r) {
                is ReaderClient.Result.Text -> index.put(f, r.text, if (r.text.isEmpty()) NOTHING else READ, tries)
                ReaderClient.Result.Unreadable -> index.put(f, "", NOTHING, tries)
                ReaderClient.Result.Lost -> index.put(f, "", LOST, tries + 1)
                ReaderClient.Result.NoReader -> { _status.value = _status.value.copy(running = false, current = null); return }
            }
            System.currentTimeMillis().let { if (it - counted > 3000) { counted = it; refresh() } }
        }
        _status.value = _status.value.copy(running = false, done = todo.size, current = null)
        index.settle()
        refresh()
    }

    /** Relit le nombre de fichiers et la taille de l'index. */
    fun refresh() { runCatching { _status.value = _status.value.copy(indexed = index.count(), bytes = index.bytes) } }

    // ------------------------------------------------------------------ Changements faits dans Fichiers

    /**
     * Des fichiers ont été créés, supprimés, renommés ou mis au coffre : ce qui n'existe plus sort de l'index aussitôt,
     * le reste sera lu au prochain tour.
     */
    fun changed(files: List<File>) {
        if (!index.exists && !active) return
        app.scope.launch(Dispatchers.IO) {
            runCatching {
                val gone = files.filter { !it.exists() }
                index.forget(gone.map { it.path })
                if (gone.isNotEmpty()) index.settle()
            }
            start(now = true)
        }
    }

    /** On ne sait pas exactement ce qui a changé (opération annulée, original supprimé par Android) : tout est revérifié. */
    fun recheck() {
        if (!index.exists) return
        app.scope.launch(Dispatchers.IO) { runCatching { tidy() }; start(now = true) }
    }

    /** Avant de mettre des fichiers au coffre : leur texte est effacé d'abord. */
    fun forget(files: List<File>) { runCatching { index.forget(files.map { it.path }); index.settle() } }

    /** Déplacés ou renommés : pas besoin de les relire. À appeler avant [changed]. */
    fun moved(pairs: List<Pair<File, File>>) {
        if (!index.exists) return
        val folders = store.contentFolders.value
        runCatching { pairs.forEach { (old, new) -> index.moved(old.path, new.path) { Scope.accepts(it.path, folders) && !Scope.quiet(it, folders) } } }
    }

    // ------------------------------------------------------------------ Recherche

    /** Fichiers dont le contenu (ou le nom) a tous les mots de [text]. */
    fun search(text: String, cancel: CancellationSignal): List<Hit> {
        if (!store.contentOn.value) return emptyList()
        val folders = store.contentFolders.value
        val hits = index.search(Query.match(text), Query.match(text, whole = true), cancel)
        val (there, gone) = hits.partition { File(it.path).exists() }
        if (gone.isNotEmpty()) recheck()
        return there.filter { Scope.accepts(it.path, folders) }
    }

    private companion object {
        const val READ = 0
        const val NOTHING = 1
        const val LOST = 2
        const val MAX_TRIES = 2
        const val JOB_REGULAR = 41
        const val JOB_NEXT = 42
    }
}

/** Réveillé par Android quand le téléphone est en charge, même appli fermée. */
class ReadJob : JobService() {
    /** Les deux rendez-vous peuvent tomber en même temps. */
    private val running = java.util.concurrent.CopyOnWriteArrayList<JobParameters>()
    private val search get() = (application as FichiersApp).content

    override fun onStartJob(p: JobParameters): Boolean {
        running += p
        return search.onCharging(this).also { if (!it) running -= p }
    }

    /** Débranché, ou temps accordé écoulé : on s'arrête, et on reprendra là où on en était. */
    override fun onStopJob(p: JobParameters): Boolean {
        running.removeAll { it.jobId == p.jobId }
        if (running.isEmpty()) search.onUnplugged()
        return true
    }

    internal fun done() { running.forEach { running -= it; jobFinished(it, false) } }
}
