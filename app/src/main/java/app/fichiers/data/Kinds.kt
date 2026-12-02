package app.fichiers.data

import java.io.File
import java.util.Locale

/** Grandes familles de fichiers : icône, couleur, catégorie, façon de l'ouvrir. */
enum class Kind(val label: String) {
    FOLDER("Dossier"),
    IMAGE("Image"),
    VIDEO("Vidéo"),
    AUDIO("Audio"),
    PDF("PDF"),
    DOCUMENT("Document"),
    SHEET("Tableur"),
    SLIDES("Présentation"),
    TEXT("Texte"),
    CODE("Code"),
    ARCHIVE("Archive"),
    APK("Application"),
    EBOOK("Livre"),
    FONT("Police"),
    OTHER("Fichier"),
}

object Kinds {

    private val byExtension: Map<String, Pair<Kind, String>> = buildMap {
        fun put(kind: Kind, mime: String, vararg ext: String) = ext.forEach { put(it, kind to mime) }
        put(Kind.IMAGE, "image/jpeg", "jpg", "jpeg", "jpe", "jfif")
        put(Kind.IMAGE, "image/png", "png")
        put(Kind.IMAGE, "image/gif", "gif")
        put(Kind.IMAGE, "image/webp", "webp")
        put(Kind.IMAGE, "image/heic", "heic")
        put(Kind.IMAGE, "image/heif", "heif")
        put(Kind.IMAGE, "image/avif", "avif")
        put(Kind.IMAGE, "image/bmp", "bmp")
        put(Kind.IMAGE, "image/svg+xml", "svg")
        put(Kind.IMAGE, "image/x-icon", "ico")
        put(Kind.IMAGE, "image/x-adobe-dng", "dng")
        put(Kind.IMAGE, "image/tiff", "tif", "tiff")
        put(Kind.VIDEO, "video/mp4", "mp4", "m4v")
        put(Kind.VIDEO, "video/x-matroska", "mkv")
        put(Kind.VIDEO, "video/webm", "webm")
        put(Kind.VIDEO, "video/3gpp", "3gp")
        put(Kind.VIDEO, "video/quicktime", "mov")
        put(Kind.VIDEO, "video/x-msvideo", "avi")
        put(Kind.VIDEO, "video/mp2t", "ts")
        put(Kind.AUDIO, "audio/mpeg", "mp3")
        put(Kind.AUDIO, "audio/mp4", "m4a", "aac")
        put(Kind.AUDIO, "audio/ogg", "ogg", "oga", "opus")
        put(Kind.AUDIO, "audio/flac", "flac")
        put(Kind.AUDIO, "audio/x-wav", "wav")
        put(Kind.AUDIO, "audio/amr", "amr")
        put(Kind.AUDIO, "audio/midi", "mid", "midi")
        put(Kind.PDF, "application/pdf", "pdf")
        put(Kind.DOCUMENT, "application/msword", "doc")
        put(Kind.DOCUMENT, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx")
        put(Kind.DOCUMENT, "application/vnd.oasis.opendocument.text", "odt")
        put(Kind.DOCUMENT, "application/rtf", "rtf")
        put(Kind.SHEET, "application/vnd.ms-excel", "xls")
        put(Kind.SHEET, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx")
        put(Kind.SHEET, "application/vnd.oasis.opendocument.spreadsheet", "ods")
        put(Kind.SHEET, "text/csv", "csv")
        put(Kind.SLIDES, "application/vnd.ms-powerpoint", "ppt")
        put(Kind.SLIDES, "application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx")
        put(Kind.SLIDES, "application/vnd.oasis.opendocument.presentation", "odp")
        put(Kind.TEXT, "text/plain", "txt", "log", "ini", "cfg", "conf", "nfo", "srt", "vtt", "properties", "env")
        put(Kind.TEXT, "text/markdown", "md", "markdown")
        put(Kind.CODE, "application/json", "json")
        put(Kind.CODE, "text/xml", "xml")
        put(Kind.CODE, "text/html", "html", "htm")
        put(Kind.CODE, "text/css", "css")
        put(Kind.CODE, "text/javascript", "js", "mjs")
        put(Kind.CODE, "text/plain", "kt", "kts", "java", "py", "c", "h", "cpp", "hpp", "rs", "go", "swift", "ts", "tsx",
            "jsx", "sh", "bash", "zsh", "yml", "yaml", "toml", "gradle", "sql", "php", "rb", "lua", "dart", "cs")
        put(Kind.ARCHIVE, "application/zip", "zip")
        put(Kind.ARCHIVE, "application/x-7z-compressed", "7z")
        put(Kind.ARCHIVE, "application/vnd.rar", "rar")
        put(Kind.ARCHIVE, "application/x-tar", "tar")
        put(Kind.ARCHIVE, "application/gzip", "gz", "tgz")
        put(Kind.ARCHIVE, "application/x-bzip2", "bz2", "tbz2")
        put(Kind.ARCHIVE, "application/x-xz", "xz", "txz")
        put(Kind.APK, "application/vnd.android.package-archive", "apk")
        put(Kind.EBOOK, "application/epub+zip", "epub")
        put(Kind.EBOOK, "application/x-mobipocket-ebook", "mobi")
        put(Kind.FONT, "font/ttf", "ttf")
        put(Kind.FONT, "font/otf", "otf")
        put(Kind.OTHER, "text/calendar", "ics")
        put(Kind.OTHER, "text/x-vcard", "vcf")
    }

    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun kind(file: File): Kind = if (file.isDirectory) Kind.FOLDER else kindOf(file.name)

    fun kindOf(name: String): Kind = byExtension[extension(name)]?.first ?: Kind.OTHER

    /** Type MIME pour ouvrir ou partager (« application/octet-stream » si inconnu). */
    fun mime(name: String): String = byExtension[extension(name)]?.second ?: "application/octet-stream"

    /** S'ouvre comme du texte dans l'éditeur intégré. */
    fun isText(name: String) = kindOf(name).let { it == Kind.TEXT || it == Kind.CODE } || extension(name) == "csv"

    /** Archive que Fichiers sait lire. */
    fun isArchive(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return kindOf(name) == Kind.ARCHIVE || n.endsWith(".tar.gz") || n.endsWith(".tar.xz") || n.endsWith(".tar.bz2")
    }

    /** A une vignette (image, vidéo, PDF, APK). */
    fun hasThumbnail(name: String) = kindOf(name) in setOf(Kind.IMAGE, Kind.VIDEO, Kind.PDF, Kind.APK, Kind.AUDIO)

    val DOCUMENT_KINDS = setOf(Kind.PDF, Kind.DOCUMENT, Kind.SHEET, Kind.SLIDES, Kind.TEXT, Kind.EBOOK)
}
