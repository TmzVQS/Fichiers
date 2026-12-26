package app.fichiers.content

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.CancellationSignal
import android.os.PowerManager
import android.os.SystemClock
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
 * ouvert ou que le téléphone est en charge. Commencée appli ouverte, l'analyse continue quand on la quitte si
 * « Continuer appli fermée » est allumé ([IndexService], avec sa notification) ; coupée par Android, elle repart seule. Chaque fichier lu est enregistré aussitôt : une coupure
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
        /** Photos reconnues. */
        val photos: Int = 0,
    )

    /** Téléchargement du modèle qui reconnaît les photos. */
    sealed interface Fetch {
        data object Idle : Fetch
        data class Running(val progress: Float) : Fetch
        data object Failed : Fetch
    }

    private val store = app.store
    private val index = ContentIndex(app)
    private val reader = ReaderClient(app)
    private val model = VisionModel(app)
    private val vision by lazy { Vision(model) }

    /** Ce téléphone peut reconnaître les photos. */
    val photosSupported get() = model.supported
    private val _fetch = MutableStateFlow<Fetch>(Fetch.Idle)
    val fetch: StateFlow<Fetch> = _fetch.asStateFlow()
    private var fetching: Job? = null

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _background = MutableStateFlow(false)
    /** L'analyse en cours a le droit de continuer appli fermée : [IndexService] tient tant que c'est vrai. */
    val background: StateFlow<Boolean> = _background.asStateFlow()

    @Volatile private var visible = false
    @Volatile private var job: ReadJob? = null
    private var work: Job? = null
    /** Dernière analyse lancée, même annulée : la suivante attend qu'elle ait tout rendu. */
    private var last: Job? = null
    /** Quelque chose a changé pendant l'analyse : un tour de plus à la fin. */
    @Volatile private var again = false
    @Volatile private var lastPass = 0L
    /** « Arrêter » touché : rien ne repart seul sur batterie avant la prochaine ouverture. */
    private var halted by store::contentHalted

    private val active get() = store.contentOn.value && !store.contentPaused.value

    // ------------------------------------------------------------------ Réglages

    fun setOn(on: Boolean) {
        store.setContentOn(on)
        if (on) { store.setContentPaused(false); fetchModel() }
        else if (downloading) { fetching?.cancel(); _fetch.value = Fetch.Idle; _background.value = false }
        settingsChanged()
    }
    fun setPaused(paused: Boolean) { store.setContentPaused(paused); settingsChanged() }

    /** Continuer quand on quitte l'appli. Éteint pendant une analyse : elle continue, mais s'arrêtera avec l'appli. */
    fun setBackground(on: Boolean) {
        store.setContentBackground(on)
        if (!on) _background.value = downloading else if (_status.value.running) keepGoing()
        schedule()
    }

    fun setFolders(folders: List<String>) {
        store.setContentFolders(folders)
        // Un dossier décoché quitte l'index tout de suite
        app.scope.launch(Dispatchers.IO) { tidy(); refresh() }
        settingsChanged()
    }

    /** Retrouver aussi les photos par ce qu'elles montrent. Éteint : ce qui est déjà fait est gardé, « Effacer l'index » l'enlève. */
    fun setPhotos(on: Boolean) {
        store.setContentPhotos(on)
        if (on) fetchModel() else { fetching?.cancel(); _fetch.value = Fetch.Idle; if (work?.isActive != true) _background.value = false }
        settingsChanged()
    }

    /** Télécharge le modèle s'il manque ; l'analyse des photos suit d'elle-même. */
    @Synchronized
    fun fetchModel() {
        if (!store.contentOn.value || !store.contentPhotos.value || !model.supported || model.ready || _fetch.value is Fetch.Running) return
        _fetch.value = Fetch.Running(0f)
        // Demandé à l'instant par la personne : il continue si elle quitte l'appli, même « Continuer appli fermée » éteint
        if (visible) hold()
        val before = fetching
        fetching = app.scope.launch(Dispatchers.IO) {
            before?.join()
            _fetch.value = try {
                var shown = 0f
                var tries = 0
                while (true) try {
                    model.fetch { p -> if (p - shown >= 0.01f && isActive) { shown = p; tries = 0; _fetch.value = Fetch.Running(p) } }
                    break
                } catch (e: java.io.IOException) {
                    // Réseau perdu un moment (tunnel, passage du Wi-Fi à la 4G) : personne ne regarde, on réessaie seul
                    if (++tries > 6) throw e
                    delay(tries * 5_000L)
                }
                Fetch.Idle
            } catch (e: CancellationException) { throw e } catch (_: Exception) { Fetch.Failed }
            downloaded()
        }
    }

    private val downloading get() = _fetch.value is Fetch.Running

    /** Fini ou abandonné : l'analyse prend la suite si elle en a le droit, sinon la notification s'en va. */
    @Synchronized
    private fun downloaded() {
        if (model.ready && active && (visible || job != null || store.contentBackground.value)) start(now = true)
        if (work?.isActive != true || !store.contentBackground.value) _background.value = false
        schedule()
    }

    /** Efface l'index et éteint la recherche dans le contenu. */
    fun erase() {
        store.setContentOn(false)
        store.setContentPhotos(false)
        fetching?.cancel()
        _fetch.value = Fetch.Idle
        _background.value = false
        val download = fetching
        settingsChanged()
        val before = last
        app.scope.launch(Dispatchers.IO) {
            // L'analyse en cours s'arrête d'abord : elle ne doit rien réécrire après
            before?.join(); download?.join()
            index.erase()
            vision.close()
            model.erase()
            store.contentUnfinished = true
            _status.value = Status(indexed = 0)
        }
    }

    private fun settingsChanged() { stop(); schedule(); start(now = true) }

    // ------------------------------------------------------------------ Quand travailler

    fun onAppVisible() {
        visible = true
        halted = false
        // Téléchargement coupé en quittant l'appli : il reprend où il en était
        fetchModel()
        // Analyse commencée en charge, appli fermée : elle pourra continuer une fois débranché
        if (_status.value.running) keepGoing()
        start(now = false)
    }

    fun onAppHidden() {
        visible = false
        // Quittée pendant qu'elle cherchait les nouveaux fichiers : il reste du travail, Android le reprendra
        if (active && work?.isActive == true && store.contentBackground.value) store.contentUnfinished = true
        // Le téléchargement seul ne donne pas à l'analyse le droit de continuer
        if (job == null && !(_background.value && store.contentBackground.value)) stop()
        schedule()
    }

    /** L'analyse continuera appli fermée. Seulement appli visible : Android refuse de démarrer ce service depuis l'arrière-plan. */
    private fun keepGoing() {
        if (!active || !visible || !store.contentBackground.value || sparing()) return
        hold()
    }

    /** Demande à Android de garder l'appli en vie, avec la notification. */
    private fun hold() {
        if (_background.value) return
        _background.value = true
        // Refusé (appli quittée à l'instant) : comme avant, elle s'arrête avec l'appli
        if (runCatching { app.startForegroundService(Intent(app, IndexService::class.java)) }.isFailure) {
            _background.value = false
            if (!visible && job == null) stop()
        }
    }

    /** Mise à jour installée pendant une analyse : elle reprend tout de suite, avec sa notification (Android l'autorise à ce moment-là). */
    internal fun onUpdated() {
        if (visible || halted || !unfinished || !store.contentBackground.value || sparing()) return
        hold()
        fetchModel()
        start(now = true)
        schedule()
    }

    /** « Arrêter » dans la notification : reprendra à la prochaine ouverture, ou en charge. */
    internal fun stopBackground() {
        // Téléchargement compris : ce qui est reçu est gardé, il reprendra à la prochaine ouverture
        if (downloading) { fetching?.cancel(); _fetch.value = Fetch.Idle }
        _background.value = false
        halted = true
        // Le rendez-vous sur batterie est annulé par schedule() ; celui de la charge garde le droit de travailler
        if (job == null) stop()
        schedule()
    }

    /** Temps accordé par Android écoulé (6 h par jour) : comme si l'option était éteinte, jusqu'à la prochaine analyse. */
    internal fun backgroundTimedOut() {
        _background.value = false
        if (!visible && job == null) stop()
        schedule()
    }

    /** Rendez-vous donné par Android : on peut travailler, appli fermée comprise. Faux : rien à faire. */
    internal fun onGranted(j: ReadJob): Boolean {
        if (!active) return false
        job = j
        start(now = true)
        return true
    }

    /** Il reste des fichiers à lire. */
    internal val unfinished get() = active && store.contentUnfinished

    /** Débranché, ou temps accordé écoulé. */
    internal fun onRevoked() { job = null; if (!visible && !_background.value) stop() }

    /** Rendez-vous donnés à Android : en charge, et sur batterie pour finir une analyse coupée (« Continuer appli fermée »). */
    @Synchronized
    private fun schedule() {
        val js = app.getSystemService(JobScheduler::class.java) ?: return
        if (!active) { js.cancel(JOB_NEXT); js.cancel(JOB_REGULAR); js.cancel(JOB_RESUME); return }
        val target = ComponentName(app, ReadJob::class.java)
        runCatching {
            // Régulier : les fichiers arrivés depuis, même si Fichiers n'est jamais ouvert
            if (js.getPendingJob(JOB_REGULAR) == null) js.schedule(JobInfo.Builder(JOB_REGULAR, target)
                .setRequiresCharging(true).setPeriodic(6 * 3600_000L).setPersisted(true).build())
            // Ce qui reste à lire maintenant : dès la prochaine charge
            if ((store.contentUnfinished || _status.value.let { it.total > it.done }) && js.getPendingJob(JOB_NEXT) == null) js.schedule(JobInfo.Builder(JOB_NEXT, target)
                .setRequiresCharging(true).setPersisted(true).build())
            // Appli fermée par Android, mise à jour, redémarrage : l'analyse repart seule, sans attendre qu'on rouvre l'appli.
            // Android accorde environ 10 min à la fois, puis la rappelle.
            if (!store.contentBackground.value || halted) js.cancel(JOB_RESUME)
            else if (store.contentUnfinished && js.getPendingJob(JOB_RESUME) == null) js.schedule(JobInfo.Builder(JOB_RESUME, target)
                .setRequiresBatteryNotLow(true).setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(true).build())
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
        if (!visible && job == null && !_background.value) { if (now) lastPass = 0; return }
        if (work?.isActive == true) { again = true; return }
        // Retours rapprochés dans l'appli : pas un parcours des dossiers à chaque fois
        if (!now && System.currentTimeMillis() - lastPass < 2 * 60_000) return
        val before = last
        work = app.scope.launch(Dispatchers.IO) {
            before?.join()
            // Première analyse, ou interrompue : il y a du travail, on peut quitter l'appli tout de suite
            if (store.contentUnfinished) keepGoing()
            if (!now) delay(1500)
            try {
                do { again = false; pass() } while (!finished())
                // Arrêtée pour batterie faible : reprend dès la prochaine ouverture, sans délai
                lastPass = if (_status.value.lowBattery) 0 else System.currentTimeMillis()
                job?.let { it.done(); job = null }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { job?.let { it.done(); job = null } } // disque plein… : on réessaiera
            finally {
                reader.close()
                _status.value = _status.value.copy(running = false, current = null)
                // Sauf si une autre analyse a déjà pris la suite : la notification est à elle
                val mine = currentCoroutineContext()[Job]
                synchronized(this@ContentSearch) { if (last === mine) _background.value = downloading }
            }
        }.also { last = it }
    }

    /** Vrai s'il n'y a rien eu de nouveau pendant le tour ; un changement qui arrive juste après lancera une autre analyse. */
    @Synchronized
    private fun finished(): Boolean = !again.also { if (!it) work = null }

    /** Retire de l'index ce qui n'existe plus ou n'a plus le droit d'y être. Renvoie ce qui reste. */
    private fun tidy(): Map<String, ContentIndex.Known> {
        val known = index.known()
        val paths = known.keys + index.looked().keys
        if (paths.isEmpty()) return known
        val folders = store.contentFolders.value
        // Carte SD ou clé USB retirée : ses fichiers ne sont pas « supprimés », leur texte attend son retour
        val mounted = Volumes.list(app).map { it.root.path + "/" }
        val quiet = HashMap<String?, Boolean>()
        val gone = paths.filter { p ->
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
        // Appli fermée et batterie faible : même pas un parcours des dossiers
        if (!visible && sparing()) { _status.value = _status.value.copy(lowBattery = true); schedule(); return }
        val known = tidy()
        refresh()
        if (!active) return
        fun unread(f: Scope.Found): Boolean {
            val k = known[f.path]
            return k == null || k.size != f.size || k.modified != f.modified || (k.state == LOST && k.tries < MAX_TRIES)
        }
        val photos = store.contentPhotos.value && model.ready
        val looked = if (photos) index.looked() else emptyMap()
        fun unseen(f: Scope.Found): Boolean {
            if (!photos || f.family != DocText.Family.IMAGE) return false
            val k = looked[f.path]
            return k == null || k.size != f.size || k.modified != f.modified || k.tries in 1 until MAX_TRIES
        }
        val todo = Scope.walk(store.contentFolders.value) { !context.isActive }.filter { unread(it) || unseen(it) }
        context.ensureActive()
        _status.value = _status.value.copy(running = todo.isNotEmpty(), done = 0, total = todo.size, lowBattery = false)
        if (todo.isNotEmpty()) { store.contentUnfinished = true; keepGoing() }
        var counted = System.currentTimeMillis()
        for ((i, f) in todo.withIndex()) {
            context.ensureActive()
            if (sparing()) { _status.value = _status.value.copy(running = false, current = null, lowBattery = true); schedule(); return }
            _status.value = _status.value.copy(done = i, current = File(f.path).name)
            val tries = known[f.path]?.takeIf { it.size == f.size && it.modified == f.modified }?.tries ?: 0
            // Déplacé ou supprimé depuis le début du tour
            if (!File(f.path).exists()) continue
            val began = SystemClock.elapsedRealtime()
            if (unseen(f)) {
                val r = reader.look(File(f.path))
                context.ensureActive()
                when (r) {
                    is ReaderClient.Result.Seen -> index.putPhoto(f, r.look, 0)
                    ReaderClient.Result.Lost -> index.putPhoto(f, null, (looked[f.path]?.takeIf { it.size == f.size && it.modified == f.modified }?.tries ?: 0) + 1)
                    ReaderClient.Result.NoReader -> { _status.value = _status.value.copy(running = false, current = null); return }
                    else -> index.putPhoto(f, null, 0)
                }
            }
            val r = if (unread(f)) reader.read(File(f.path)) else null
            context.ensureActive()
            when (r) {
                null, is ReaderClient.Result.Seen -> {}
                is ReaderClient.Result.Text -> index.put(f, r.text, if (r.text.isEmpty()) NOTHING else READ, tries)
                ReaderClient.Result.Unreadable -> index.put(f, "", NOTHING, tries)
                ReaderClient.Result.Lost -> index.put(f, "", LOST, tries + 1)
                ReaderClient.Result.NoReader -> { _status.value = _status.value.copy(running = false, current = null); return }
            }
            System.currentTimeMillis().let { if (it - counted > 3000) { counted = it; refresh() } }
            breathe(SystemClock.elapsedRealtime() - began)
        }
        _status.value = _status.value.copy(running = false, done = todo.size, current = null)
        store.contentUnfinished = false
        index.settle()
        refresh()
    }

    /**
     * Entre deux fichiers, appli fermée : sur batterie, deux fois plus de repos que de lecture ; téléphone chaud, on
     * attend qu'il refroidisse. Appli ouverte ou téléphone en charge : à pleine vitesse, comme avant.
     */
    private suspend fun breathe(spentMs: Long) {
        if (visible) return
        val power = app.getSystemService(PowerManager::class.java)
        while (!visible && power != null && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) delay(20_000)
        if (!visible && app.getSystemService(BatteryManager::class.java)?.isCharging != true) delay((spentMs * 2).coerceAtMost(10_000))
    }

    /** Relit le nombre de fichiers et la taille de l'index. */
    fun refresh() { runCatching { _status.value = _status.value.copy(indexed = index.count(), bytes = index.bytes, photos = index.countPhotos()) } }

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

    private var lastWords: Pair<String, FloatArray>? = null
    private var resting: Job? = null

    /** Photos qui montrent ce que décrit [text] (« plage », « chien dans la neige »), de la plus sûre à la moins sûre. */
    fun photos(text: String, cancel: CancellationSignal): List<Hit> {
        if (!store.contentOn.value || !store.contentPhotos.value || !Look.describes(text) || !model.ready || index.countPhotos() == 0) return emptyList()
        val folders = store.contentFolders.value
        val hits = index.photos(words(FrenchQuery.toEnglish(text)), FrenchQuery.knows(text), cancel)
        val (there, gone) = hits.partition { File(it.path).exists() }
        if (gone.isNotEmpty()) recheck()
        return there.filter { Scope.accepts(it.path, folders) }
    }

    @Synchronized
    private fun words(english: String): FloatArray {
        lastWords?.let { if (it.first == english) return it.second }
        return vision.text(english).also {
            lastWords = english to it
            // Recherche finie : la mémoire du modèle est rendue
            resting?.cancel()
            resting = app.scope.launch { delay(20_000); vision.close() }
        }
    }

    internal companion object {
        const val READ = 0
        const val NOTHING = 1
        const val LOST = 2
        const val MAX_TRIES = 2
        const val JOB_REGULAR = 41
        const val JOB_NEXT = 42
        const val JOB_RESUME = 43
    }
}

class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) (context.applicationContext as FichiersApp).content.onUpdated()
    }
}

/** Réveillé par Android appli fermée : téléphone en charge, ou analyse coupée à finir. */
class ReadJob : JobService() {
    /** Les deux rendez-vous peuvent tomber en même temps. */
    private val running = java.util.concurrent.CopyOnWriteArrayList<JobParameters>()
    private val search get() = (application as FichiersApp).content

    override fun onStartJob(p: JobParameters): Boolean {
        running += p
        return search.onGranted(this).also { if (!it) running -= p }
    }

    /** Débranché, ou temps accordé écoulé : on s'arrête, et on reprendra là où on en était. */
    override fun onStopJob(p: JobParameters): Boolean {
        running.removeAll { it.jobId == p.jobId }
        if (running.isEmpty()) search.onRevoked()
        return true
    }

    internal fun done() { running.forEach { running -= it; jobFinished(it, it.jobId == ContentSearch.JOB_RESUME && search.unfinished) } }
}
