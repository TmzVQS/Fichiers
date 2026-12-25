package app.fichiers.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException

/** Que faire quand un élément du même nom existe déjà à l'arrivée. */
enum class ConflictChoice { REPLACE, KEEP_BOTH, SKIP, MERGE }

/** [target] existe déjà ; [bothFolders] : les deux sont des dossiers (on propose alors « Fusionner »). */
data class Conflict(val source: File, val target: File) {
    val bothFolders: Boolean get() = source.isDirectory && target.isDirectory
    /** Un fichier et un dossier du même nom : remplacer efface tout le dossier. */
    val mixed: Boolean get() = source.isDirectory != target.isDirectory
}

data class Progress(
    val doneBytes: Long,
    val totalBytes: Long,
    val doneItems: Int,
    val totalItems: Int,
    val current: String,
) {
    /** « 12 Mo sur 98 Mo », ou « 3 sur 12 » quand on compte des éléments (suppression). */
    val label: String get() = if (totalBytes > 0) "${Fs.formatSize(doneBytes)} sur ${Fs.formatSize(totalBytes)}" else "$doneItems sur $totalItems"
    val measurable: Boolean get() = totalBytes > 0 || totalItems > 1
    val fraction: Float get() = if (totalBytes <= 0) (if (totalItems == 0) 0f else doneItems.toFloat() / totalItems) else (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

data class TransferResult(
    /** Fichiers et dossiers créés à l'arrivée (à signaler à la galerie). */
    val created: List<File>,
    /** Chemins disparus (déplacements) : à retirer de l'index des médias. */
    val removed: List<File>,
    val skipped: Int,
    val errors: List<String>,
    /** Parmi les éléments demandés, ceux laissés à leur place ([skipped] compte aussi ceux des sous-dossiers). */
    val skippedTop: Int = 0,
    /** Déplacements vraiment faits : ancien et nouvel emplacement. */
    val moved: List<Pair<File, File>> = emptyList(),
)

/**
 * Copie ou déplace des éléments vers un dossier, avec progression, annulation (celle de la coroutine)
 * et choix en cas de conflit. Un déplacement sur le même stockage est un simple renommage (instantané).
 */
class Transfer(
    private val onConflict: suspend (Conflict) -> Pair<ConflictChoice, Boolean>,
    private val onProgress: (Progress) -> Unit = {},
) {
    private var fileChoice: ConflictChoice? = null
    private var folderChoice: ConflictChoice? = null
    private var doneBytes = 0L
    private var totalBytes = 0L
    private var doneItems = 0
    private var totalItems = 0
    private val created = mutableListOf<File>()
    private val removed = mutableListOf<File>()
    private val errors = mutableListOf<String>()
    private var skipped = 0
    private var skippedTop = 0
    private val moved = mutableListOf<Pair<File, File>>()

    suspend fun run(sources: List<File>, destDir: File, move: Boolean): TransferResult {
        val job = currentCoroutineContext()[Job]
        val cancelled = { job?.isActive == false }
        totalItems = sources.size
        totalBytes = sources.sumOf { Fs.size(it, cancelled) }
        if (!destDir.isDirectory && !destDir.mkdirs()) throw IOException("Dossier d'arrivée introuvable : ${destDir.path}")
        for (src in sources) {
            currentCoroutineContext().ensureActive()
            report(src.name)
            if (!src.exists()) { errors += "${src.name} : introuvable"; continue }
            if (src.isDirectory && Fs.isInside(destDir, src)) {
                errors += "${src.name} : impossible de le mettre dans lui-même"
                continue
            }
            if (move && src.parentFile?.canonicalPath == destDir.canonicalPath) { skipped++; skippedTop++; doneItems++; continue }
            try {
                val at = item(src, File(destDir, src.name), move, cancelled, top = true)
                if (at == null) skippedTop++ else if (move && !src.exists()) moved += src to at
            } catch (e: Fs.CancelledException) {
                throw kotlinx.coroutines.CancellationException("Annulé")
            } catch (e: IOException) {
                errors += "${src.name} : ${Fs.explain(e)}"
            }
            doneItems++
            report(src.name)
        }
        return TransferResult(created.toList(), removed.toList(), skipped, errors.toList(), skippedTop, moved.toList())
    }

    private fun report(current: String) = onProgress(Progress(doneBytes, totalBytes, doneItems, totalItems, current))

    /** Renvoie l'emplacement d'arrivée (null : ignoré). */
    private suspend fun item(src: File, wanted: File, move: Boolean, cancelled: () -> Boolean, top: Boolean): File? {
        currentCoroutineContext().ensureActive()
        var target = wanted
        if (target.exists() || Fs.isSymlink(target)) {
            // Copier un élément dans son propre dossier : on crée « nom (1) » sans rien demander
            val choice = if (!move && top && target.canonicalPath == src.canonicalPath) ConflictChoice.KEEP_BOTH else choose(Conflict(src, target))
            when (choice) {
                ConflictChoice.SKIP -> { skipped++; doneBytes += Fs.size(src); report(src.name); return null }
                ConflictChoice.KEEP_BOTH -> target = Fs.uniqueTarget(target.parentFile!!, target.name, src.isDirectory)
                ConflictChoice.MERGE -> if (src.isDirectory && target.isDirectory) { mergeInto(src, target, move, cancelled); return target }
                    else if (!Fs.deleteRecursive(target)) throw IOException("impossible de remplacer ${target.name}")
                ConflictChoice.REPLACE -> if (!src.isDirectory && !target.isDirectory) {
                    replaceFile(src, target, move, cancelled); return target
                } else { replaceOther(src, target, move, cancelled); return target }
            }
        }
        if (move && src.renameTo(target)) {
            doneBytes += Fs.size(target)
            created += target
            removed += src
            report(src.name)
            return target
        }
        if (src.isDirectory) {
            if (!target.mkdirs() && !target.isDirectory) throw IOException("impossible de créer ${target.name}")
            created += target
            mergeInto(src, target, move, cancelled)
        } else {
            Fs.copyFile(src, target, { doneBytes += it; report(src.name) }, cancelled)
            created += target
            if (move) { if (src.delete()) removed += src else errors += "${src.name} : copié, mais l'original n'a pas pu être supprimé" }
        }
        return target
    }

    /** Verse le contenu de [src] dans le dossier existant [target] ; supprime [src] s'il a été vidé (déplacement). */
    private suspend fun mergeInto(src: File, target: File, move: Boolean, cancelled: () -> Boolean) {
        (src.listFiles() ?: emptyArray()).sortedBy { it.name }.forEach { child ->
            item(child, File(target, child.name), move, cancelled, top = false)
        }
        if (move && (src.listFiles()?.isEmpty() != false)) { if (src.delete()) removed += src }
    }

    /** Remplace un fichier sans jamais perdre l'ancien si la copie échoue (copie à côté, puis échange). */
    private fun replaceFile(src: File, target: File, move: Boolean, cancelled: () -> Boolean) {
        if (move) {
            val backup = Fs.uniqueTarget(target.parentFile!!, ".${target.name}.ancien", true)
            if (target.renameTo(backup)) {
                if (src.renameTo(target)) {
                    backup.delete(); doneBytes += target.length(); created += target; removed += src; report(src.name); return
                }
                backup.renameTo(target) // renommage impossible (autre stockage) : on remet l'ancien et on copie
            }
        }
        val tmp = Fs.uniqueTarget(target.parentFile!!, ".${target.name}.partiel", true)
        Fs.copyFile(src, tmp, { doneBytes += it; report(src.name) }, cancelled)
        if (!target.delete() || !tmp.renameTo(target)) { tmp.delete(); throw IOException("impossible de remplacer ${target.name}") }
        created += target
        if (move) { if (src.delete()) removed += src else errors += "${src.name} : copié, mais l'original n'a pas pu être supprimé" }
    }

    /**
     * Un dossier et un fichier du même nom : l'ancien est mis de côté et n'est effacé qu'une fois le nouveau en place.
     * Refusé si l'ancien contient ce qu'on déplace (il serait effacé avec).
     */
    private suspend fun replaceOther(src: File, target: File, move: Boolean, cancelled: () -> Boolean) {
        if (Fs.isInside(src, target)) throw IOException("impossible de remplacer le dossier qui le contient")
        val backup = Fs.uniqueTarget(target.parentFile!!, ".${target.name}.ancien", true)
        if (!target.renameTo(backup)) throw IOException("impossible de remplacer ${target.name}")
        try {
            item(src, target, move, cancelled, top = false)
        } catch (t: Throwable) {
            // Déplacement interrompu : ce qui est déjà arrivé n'est plus à l'ancien endroit, on n'y touche pas
            if (!move) Fs.deleteRecursive(target)
            backup.renameTo(Fs.uniqueTarget(target.parentFile!!, target.name, backup.isDirectory))
            throw t
        }
        Fs.deleteRecursive(backup)
    }

    private suspend fun choose(c: Conflict): ConflictChoice {
        // Remplacer un dossier par un fichier (ou l'inverse) : toujours demandé, jamais entraîné par « pour les suivants »
        if (c.mixed) return onConflict(c).first
        val remembered = if (c.bothFolders) folderChoice else fileChoice
        if (remembered != null) return remembered
        val (choice, forAll) = onConflict(c)
        if (forAll) { if (c.bothFolders) folderChoice = choice else fileChoice = choice }
        return choice
    }
}
