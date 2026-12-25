package app.fichiers.data

import android.content.Context
import android.provider.MediaStore
import java.io.File

/** Un élément affiché dans une liste. */
data class Entry(
    val file: File,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
) {
    val name: String get() = file.name
    val path: String get() = file.path
    val kind: Kind get() = if (isDir) Kind.FOLDER else Kinds.kindOf(file.name)

    companion object {
        fun of(f: File) = Entry(f, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    }
}

/** Catégories de l'accueil (comme « Images », « Documents »… dans les explorateurs). */
enum class Category(val label: String, val kind: Kind) {
    IMAGES("Images", Kind.IMAGE),
    VIDEOS("Vidéos", Kind.VIDEO),
    AUDIO("Audio", Kind.AUDIO),
    DOCUMENTS("Documents", Kind.DOCUMENT),
    DOWNLOADS("Téléchargés", Kind.FOLDER),
    ARCHIVES("Archives", Kind.ARCHIVE),
    APKS("Fichiers APK", Kind.APK),
}

/**
 * Requêtes sur l'index des fichiers d'Android (MediaStore) : instantanées, même avec des dizaines de
 * milliers de fichiers. Avec « Accès à tous les fichiers », il couvre tous les fichiers du stockage partagé.
 */
object Media {

    private val DOC_EXT = listOf("pdf", "doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp", "txt", "md", "epub", "mobi")
    private val ARCHIVE_EXT = listOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz")
    private const val NOT_TRASH = "_data NOT LIKE '%/${Fs.TRASH_DIR}/%'"

    private fun extClause(ext: List<String>) = "(" + ext.joinToString(" OR ") { "_data LIKE '%.$it'" } + ")"

    fun selection(c: Category): String? = when (c) {
        Category.IMAGES -> "media_type = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
        Category.VIDEOS -> "media_type = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
        Category.AUDIO -> "media_type = ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}"
        Category.DOCUMENTS -> extClause(DOC_EXT)
        Category.ARCHIVES -> extClause(ARCHIVE_EXT)
        Category.APKS -> "_data LIKE '%.apk'"
        Category.DOWNLOADS -> null
    }

    /** Fichiers d'une sélection SQL, du plus récent au plus ancien. */
    fun query(context: Context, where: String, args: Array<String>? = null, limit: Int = 50_000, order: String = "date_modified DESC"): List<Entry> {
        val uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val out = ArrayList<Entry>()
        val sql = "($where) AND $NOT_TRASH AND format != 12289" // 12289 = dossier
        val bundle = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, sql)
            if (args != null) putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf("_data", "_size", "date_modified"), bundle, null)?.use { c ->
                val iData = c.getColumnIndexOrThrow("_data")
                val iSize = c.getColumnIndexOrThrow("_size")
                val iDate = c.getColumnIndexOrThrow("date_modified")
                while (c.moveToNext()) {
                    val path = c.getString(iData) ?: continue
                    val f = File(path)
                    out += Entry(f, false, c.getLong(iSize), c.getLong(iDate) * 1000)
                }
            }
        }
        return out
    }

    /**
     * Fichiers d'une catégorie. [first] reçoit la liste de l'index tout de suite : vérifier que des milliers de fichiers
     * existent encore prend plusieurs secondes sur le téléphone.
     */
    fun category(context: Context, c: Category, first: (List<Entry>) -> Unit = {}): List<Entry> = when (c) {
        Category.DOWNLOADS -> {
            val dir = File(Volumes.internalRoot, "Download")
            Fs.list(dir, false).map { Entry.of(it) }.sortedByDescending { it.modified }
        }
        else -> query(context, selection(c)!!).also(first).filter { it.file.exists() }
    }

    /** (nombre, taille totale) d'une catégorie. */
    fun stats(context: Context, c: Category): Pair<Int, Long> {
        if (c == Category.DOWNLOADS) {
            val dir = File(Volumes.internalRoot, "Download")
            return (dir.list()?.count { !it.startsWith(".") } ?: 0) to Fs.size(dir)
        }
        // Android refuse les fonctions SQL (COUNT, SUM) : on additionne nous-mêmes
        val uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        return runCatching {
            context.contentResolver.query(uri, arrayOf("_size"), "(${selection(c)}) AND $NOT_TRASH AND format != 12289", null, null)?.use { cur ->
                var total = 0L
                while (cur.moveToNext()) total += cur.getLong(0)
                cur.count to total
            }
        }.getOrNull() ?: (0 to 0L)
    }

    fun recent(context: Context, limit: Int = 30): List<Entry> =
        query(context, "media_type != 0 OR " + extClause(DOC_EXT + ARCHIVE_EXT + "apk"), limit = limit * 2)
            .filter { it.file.exists() && !it.path.contains("/.") }.take(limit)

    /** Recherche par nom dans l'index ([kinds] vide = tout). */
    fun searchByName(context: Context, query: String, limit: Int = 500): List<Entry> {
        val escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return query(context, "_display_name LIKE ? ESCAPE '\\'", arrayOf("%$escaped%"), limit)
    }

    /** Gros fichiers (au-delà de [minBytes]). */
    fun large(context: Context, minBytes: Long, limit: Int = 300): List<Entry> =
        query(context, "_size >= $minBytes", limit = limit, order = "_size DESC").filter { it.file.exists() }

    /** Tous les fichiers d'au moins [minBytes] (pour chercher les doublons). */
    fun allFiles(context: Context, minBytes: Long): List<Entry> =
        query(context, "_size >= $minBytes AND _data NOT LIKE '%/Android/data/%' AND _data NOT LIKE '%/Android/obb/%'", limit = 200_000, order = "_size DESC")
}
