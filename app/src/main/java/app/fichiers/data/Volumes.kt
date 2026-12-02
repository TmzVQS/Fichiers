package app.fichiers.data

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File

/** Un espace de stockage : mémoire interne, carte SD, clé USB. */
data class Volume(
    val root: File,
    val name: String,
    val primary: Boolean,
    val removable: Boolean,
    val total: Long,
    val free: Long,
) {
    val used: Long get() = (total - free).coerceAtLeast(0)
}

object Volumes {

    fun list(context: Context): List<Volume> {
        val sm = context.getSystemService(StorageManager::class.java) ?: return listOf(primary())
        val out = sm.storageVolumes.mapNotNull { v ->
            if (v.state != Environment.MEDIA_MOUNTED && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
            val dir = v.directory ?: return@mapNotNull null
            val stat = runCatching { StatFs(dir.path) }.getOrNull()
            Volume(
                root = dir,
                name = if (v.isPrimary) "Stockage interne" else v.getDescription(context) ?: dir.name,
                primary = v.isPrimary,
                removable = v.isRemovable,
                total = stat?.totalBytes ?: 0,
                free = stat?.availableBytes ?: 0,
            )
        }
        return out.ifEmpty { listOf(primary()) }.sortedByDescending { it.primary }
    }

    private fun primary(): Volume {
        val dir = Environment.getExternalStorageDirectory()
        val stat = runCatching { StatFs(dir.path) }.getOrNull()
        return Volume(dir, "Stockage interne", true, false, stat?.totalBytes ?: 0, stat?.availableBytes ?: 0)
    }

    /** Stockage qui contient [file] (le plus précis). */
    fun of(context: Context, file: File): Volume? = list(context)
        .filter { Fs.isInside(file, it.root) }.maxByOrNull { it.root.path.length }

    fun trashFor(context: Context, file: File): Trash? = of(context, file)?.let { Trash(it.root) }

    /** Tous les éléments de toutes les corbeilles. */
    fun trashItems(context: Context): List<TrashItem> = list(context).flatMap { Trash(it.root).items() }.sortedByDescending { it.deletedAt }

    fun trashOf(context: Context, item: TrashItem): Trash = Trash(item.payload.parentFile!!.parentFile!!)

    fun purgeTrash(context: Context) = list(context).forEach { Trash(it.root).purge(Trash.KEEP_MS) }

    /** Racine du stockage interne (« /storage/emulated/0 »). */
    val internalRoot: File get() = Environment.getExternalStorageDirectory()

    /** Nom affichable d'un chemin : « Stockage interne › Download › Photos ». */
    fun pretty(context: Context, file: File): String {
        val v = of(context, file) ?: return file.path
        val rel = file.path.removePrefix(v.root.path).trim('/')
        return if (rel.isEmpty()) v.name else v.name + " › " + rel.replace("/", " › ")
    }
}
