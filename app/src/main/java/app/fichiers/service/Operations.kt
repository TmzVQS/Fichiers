package app.fichiers.service

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import androidx.core.content.ContextCompat
import app.fichiers.FichiersApp
import app.fichiers.data.Archives
import app.fichiers.data.Conflict
import app.fichiers.data.ConflictChoice
import app.fichiers.data.EmptyFolders
import app.fichiers.data.Fs
import app.fichiers.data.PasswordNeededException
import app.fichiers.data.Progress
import app.fichiers.data.Transfer
import app.fichiers.data.Trash
import app.fichiers.data.TrashItem
import app.fichiers.data.Volumes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** Une tâche sur les fichiers, exécutée l'une après l'autre, même appli fermée. */
sealed interface Op {
    val title: String

    data class Copy(val sources: List<File>, val dest: File, val move: Boolean) : Op {
        override val title get() = (if (move) "Déplacement" else "Copie") + " de " + plural(sources.size, "élément")
    }
    data class Delete(val sources: List<File>, val toTrash: Boolean) : Op {
        override val title get() = (if (toTrash) "Mise à la corbeille de " else "Suppression de ") + plural(sources.size, "élément")
    }
    data class Extract(val archive: File, val dest: File, val only: Set<String>? = null, val password: String? = null) : Op {
        override val title get() = "Extraction de ${archive.name}"
    }
    data class Compress(val sources: List<File>, val zip: File) : Op {
        override val title get() = "Compression dans ${zip.name}"
    }
    data class Restore(val items: List<TrashItem>) : Op {
        override val title get() = "Restauration de " + plural(items.size, "élément")
    }
    data class Purge(val items: List<TrashItem>) : Op {
        override val title get() = "Suppression définitive de " + plural(items.size, "élément")
    }
}

fun plural(n: Int, word: String) = "$n $word" + if (n > 1) "s" else ""

/** Message de fin (avec, parfois, de quoi annuler). */
data class Message(val text: String, val undoLabel: String? = null, val undo: (() -> Unit)? = null)

/** Question en attente : conflit de noms. */
data class ConflictPrompt(val conflict: Conflict, val answer: CompletableDeferred<Pair<ConflictChoice, Boolean>?>)

/** Question en attente : mot de passe d'une archive. */
data class PasswordPrompt(val archive: File, val wrong: Boolean, val answer: CompletableDeferred<String?>)

data class Running(val op: Op, val progress: Progress?, val queued: Int)

object Operations {

    private val queue = Channel<Op>(Channel.UNLIMITED)
    private var pending = 0
    private var started = false
    private var currentJob: Job? = null

    private val _running = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = _running.asStateFlow()

    private val _conflict = MutableStateFlow<ConflictPrompt?>(null)
    val conflict: StateFlow<ConflictPrompt?> = _conflict.asStateFlow()

    private val _password = MutableStateFlow<PasswordPrompt?>(null)
    val password: StateFlow<PasswordPrompt?> = _password.asStateFlow()

    /** Gardés jusqu'à ce que l'appli soit visible : la fin (ou l'échec) d'une longue copie se lit au retour. */
    private val _messages = Channel<Message>(8, kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val messages: kotlinx.coroutines.flow.Flow<Message> = _messages.receiveAsFlow()

    /** Incrémenté après chaque tâche : les écrans relisent leur dossier. */
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    fun notifyChanged() { _changes.value++ }

    fun start(context: Context, op: Op) {
        val app = context.applicationContext as FichiersApp
        synchronized(this) {
            pending++
            if (!started) {
                started = true
                app.scope.launch { for (next in queue) run(app, next) }
            }
        }
        queue.trySend(op)
        _running.value?.let { _running.value = it.copy(queued = pending - 1) }
        runCatching { ContextCompat.startForegroundService(app, Intent(app, OperationService::class.java)) }
    }

    /** Annule la tâche en cours (les copies partielles sont supprimées). */
    fun cancel() {
        currentJob?.cancel()
        _conflict.value?.answer?.complete(null)
        _password.value?.answer?.complete(null)
    }

    private suspend fun run(app: FichiersApp, op: Op) {
        kotlinx.coroutines.coroutineScope {
            launch {
                _running.value = Running(op, null, synchronized(this@Operations) { pending - 1 })
                try {
                    execute(app, op)
                } catch (e: CancellationException) {
                    _messages.trySend(Message("${op.title} : annulé"))
                    app.content.recheck()
                } catch (e: Throwable) {
                    _messages.trySend(Message("${op.title} : ${Fs.explain(e)}"))
                    app.content.recheck()
                }
            }.also { currentJob = it }
        }
        currentJob = null
        synchronized(this) { pending-- }
        _running.value = null
        _changes.value++
    }

    private var progressAt = 0L

    private fun progress(op: Op, p: Progress) {
        // Une dizaine de fois par seconde suffit (chaque bloc copié redessinait tout l'écran)
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - progressAt < 100 && _running.value?.progress != null) return
        progressAt = now
        _running.value = Running(op, p, synchronized(this) { pending - 1 })
    }

    private suspend fun askConflict(c: Conflict): Pair<ConflictChoice, Boolean> {
        val d = CompletableDeferred<Pair<ConflictChoice, Boolean>?>()
        _conflict.value = ConflictPrompt(c, d)
        val r = try { d.await() } finally { _conflict.value = null }
        return r ?: throw CancellationException("Annulé")
    }

    private suspend fun askPassword(archive: File, wrong: Boolean): String? {
        val d = CompletableDeferred<String?>()
        _password.value = PasswordPrompt(archive, wrong, d)
        return try { d.await() } finally { _password.value = null }
    }

    private suspend fun execute(app: FichiersApp, op: Op) {
        val job = currentCoroutineContext()[Job]
        val cancelled = { job?.isActive == false }
        when (op) {
            is Op.Copy -> {
                val r = Transfer(onConflict = ::askConflict, onProgress = { progress(op, it) }).run(op.sources, op.dest, op.move)
                if (op.move) app.content.moved(r.moved)
                scan(app, r.created + r.removed)
                // Un favori déplacé suit son dossier
                if (op.move) r.moved.forEach { (from, to) -> app.store.replaceFavoritePath(from.path, to.path) }
                val done = op.sources.size - r.skippedTop
                _messages.trySend(Message(when {
                    r.errors.isNotEmpty() -> r.errors.first() + if (r.errors.size > 1) " (et ${r.errors.size - 1} autres erreurs)" else ""
                    done == 0 && r.skipped > 0 -> "Rien à faire : " + plural(r.skipped, "élément") + " ignoré" + if (r.skipped > 1) "s" else ""
                    else -> (if (op.move) "Déplacé" else "Copié") + " : " + plural(done, "élément") +
                        if (r.skipped > 0) " (${r.skipped} ignoré${if (r.skipped > 1) "s" else ""})" else ""
                }))
            }
            is Op.Delete -> {
                val total = op.sources.size
                val trashed = mutableListOf<Pair<Trash, TrashItem>>()
                val errors = mutableListOf<String>()
                op.sources.forEachIndexed { i, f ->
                    if (cancelled()) throw CancellationException()
                    progress(op, Progress(0, 0, i, total, f.name))
                    try {
                        if (op.toTrash) {
                            val trash = Volumes.trashFor(app, f) ?: throw IOException("stockage inconnu")
                            trashed += trash to trash.put(f)
                        } else if (!Fs.deleteRecursive(f)) throw IOException("suppression refusée")
                    } catch (e: IOException) {
                        errors += "${f.name} : ${e.message}"
                    }
                }
                scan(app, op.sources)
                val ok = total - errors.size
                if (errors.isNotEmpty()) _messages.trySend(Message(errors.first()))
                else if (op.toTrash) _messages.trySend(Message(plural(ok, "élément") + " mis à la corbeille", "Annuler") {
                    start(app, Op.Restore(trashed.map { it.second }))
                })
                else _messages.trySend(Message(plural(ok, "élément") + " supprimé" + if (ok > 1) "s" else ""))
            }
            is Op.Restore -> {
                val places = op.items.mapNotNull { item ->
                    runCatching { Volumes.trashOf(app, item).restore(item) }.onFailure {
                        _messages.trySend(Message("${item.name} : ${it.message}"))
                    }.getOrNull()
                }
                scan(app, places)
                if (places.isNotEmpty()) _messages.trySend(Message("Restauré : " + plural(places.size, "élément")))
            }
            is Op.Purge -> {
                op.items.forEachIndexed { i, item ->
                    if (cancelled()) throw CancellationException()
                    progress(op, Progress(0, 0, i, op.items.size, item.name))
                    Volumes.trashOf(app, item).delete(item)
                }
                _messages.trySend(Message(plural(op.items.size, "élément") + " supprimé" + (if (op.items.size > 1) "s" else "") + " définitivement"))
            }
            is Op.Extract -> {
                var password = op.password
                val fresh = !op.dest.exists()
                val total = runCatching { Archives.list(op.archive, password).sumOf { it.size.coerceAtLeast(0) } }.getOrDefault(0L)
                var written = 0L
                while (true) {
                    try {
                        written = 0
                        val created = Archives.extract(op.archive, op.dest, password, op.only,
                            onBytes = { written += it; progress(op, Progress(written, total, 0, 1, op.archive.name)) }, cancelled = cancelled)
                        scan(app, listOf(op.dest))
                        _messages.trySend(Message("Extrait : " + plural(created.size, "fichier") + " dans « ${op.dest.name} »"))
                        break
                    } catch (e: PasswordNeededException) {
                        password = try { askPassword(op.archive, e.wrong) } catch (c: CancellationException) { null }
                        if (password == null) { if (fresh) Fs.deleteRecursive(op.dest); throw CancellationException() }
                    } catch (e: IOException) {
                        if (e !is Fs.CancelledException) {
                            // Rien n'a pu être extrait : pas de dossier vide laissé là
                            if (fresh && EmptyFolders.isEmpty(op.dest)) Fs.deleteRecursive(op.dest)
                            throw e
                        }
                        // Annulé : pas de dossier à moitié rempli
                        if (fresh) Fs.deleteRecursive(op.dest)
                        throw CancellationException()
                    }
                }
            }
            is Op.Compress -> {
                val total = op.sources.sumOf { Fs.size(it) }
                // Le nom a pu être pris pendant l'attente (autre compression) : jamais d'archive écrasée
                val zip = Fs.uniqueTarget(op.zip.parentFile!!, op.zip.name, false)
                var written = 0L
                try {
                    Archives.compress(op.sources, zip, onBytes = { written += it; progress(op, Progress(written, total, 0, 1, zip.name)) }, cancelled = cancelled)
                } catch (e: Fs.CancelledException) {
                    throw CancellationException()
                }
                scan(app, listOf(zip))
                _messages.trySend(Message("Archive créée : ${zip.name}"))
            }
        }
    }

    /** Signale les changements à l'index des médias d'Android (galeries, lecteurs) et à la recherche dans le contenu. */
    fun scan(context: Context, files: List<File>) {
        if (files.isEmpty()) return
        (context.applicationContext as FichiersApp).content.changed(files)
        runCatching { MediaScannerConnection.scanFile(context, files.map { it.path }.distinct().toTypedArray(), null, null) }
    }

    fun post(message: Message) { _messages.trySend(message) }
}
