package app.fichiers.data

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** Un élément de la corbeille. */
data class TrashItem(
    val id: String,
    val name: String,
    val originalPath: String,
    val deletedAt: Long,
    val isDir: Boolean,
    val size: Long,
    /** Le contenu, dans la corbeille. */
    val payload: File,
)

/**
 * Corbeille d'un stockage, dans un dossier caché à sa racine : mettre à la corbeille est un simple
 * renommage (instantané, même pour de gros dossiers). Chaque élément a une fiche « id.json »
 * (nom, emplacement d'origine, date). Un « .nomedia » la cache aux galeries.
 */
class Trash(volumeRoot: File) {

    val dir = File(volumeRoot, Fs.TRASH_DIR)

    private fun ensureDir() {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Corbeille inaccessible")
        File(dir, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
    }

    /** Met [file] à la corbeille. */
    fun put(file: File, now: Long = System.currentTimeMillis()): TrashItem {
        ensureDir()
        val id = UUID.randomUUID().toString()
        val payload = File(dir, id)
        val size = Fs.size(file)
        val isDir = file.isDirectory
        val item = TrashItem(id, file.name, file.absolutePath, now, isDir, size, payload)
        // La fiche d'abord : en cas de coupure, jamais d'élément sans fiche (donc jamais perdu)
        val meta = File(dir, "$id.json")
        meta.writeText(JSONObject()
            .put("name", item.name).put("path", item.originalPath).put("at", now).put("dir", isDir).put("size", size).toString())
        if (!file.renameTo(payload)) {
            meta.delete()
            throw IOException("impossible de mettre ${file.name} à la corbeille")
        }
        return item
    }

    fun items(): List<TrashItem> {
        val files = dir.listFiles() ?: return emptyList()
        return files.filter { it.name.endsWith(".json") }.mapNotNull { meta ->
            val id = meta.name.removeSuffix(".json")
            val payload = File(dir, id)
            if (!payload.exists()) {
                // Fiche sans contenu : vestige d'un échec (pas une mise à la corbeille en cours, qui dure moins d'une minute)
                if (System.currentTimeMillis() - meta.lastModified() > 60_000) meta.delete()
                return@mapNotNull null
            }
            runCatching {
                val o = JSONObject(meta.readText())
                TrashItem(id, o.getString("name"), o.getString("path"), o.getLong("at"), o.optBoolean("dir"), o.optLong("size"), payload)
            }.getOrNull()
        }.sortedByDescending { it.deletedAt }
    }

    /** Remet l'élément à sa place (sous un autre nom si la place est prise). Renvoie son emplacement. */
    fun restore(item: TrashItem): File {
        val original = File(item.originalPath)
        val parent = original.parentFile ?: throw IOException("emplacement d'origine inconnu")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("impossible de recréer ${parent.name}")
        val target = Fs.uniqueTarget(parent, original.name, item.isDir)
        if (!item.payload.renameTo(target)) throw IOException("impossible de restaurer ${item.name}")
        File(dir, "${item.id}.json").delete()
        return target
    }

    fun delete(item: TrashItem) {
        Fs.deleteRecursive(item.payload)
        File(dir, "${item.id}.json").delete()
    }

    /** Supprime pour de bon ce qui est dans la corbeille depuis plus de [maxAgeMs]. */
    fun purge(maxAgeMs: Long, now: Long = System.currentTimeMillis()): Int {
        val old = items().filter { now - it.deletedAt > maxAgeMs }
        old.forEach { delete(it) }
        return old.size
    }

    fun empty() = items().forEach { delete(it) }

    companion object {
        const val KEEP_MS = 30L * 24 * 3600 * 1000
    }
}
