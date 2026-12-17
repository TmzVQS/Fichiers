package app.fichiers.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.text.Collator
import java.util.Locale

/** Ordre d'affichage d'un dossier. */
enum class SortBy(val label: String) { NAME("Nom"), DATE("Date"), SIZE("Taille"), TYPE("Type") }

data class Sort(val by: SortBy = SortBy.NAME, val descending: Boolean = false, val foldersFirst: Boolean = true)

/** Opérations de base sur les fichiers (java.io pur, testable sans Android). */
object Fs {

    /** Nom de la corbeille à la racine de chaque stockage. */
    const val TRASH_DIR = ".Corbeille-Fichiers"

    private val collator: Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

    /** Comparaison « naturelle » : « photo 2 » avant « photo 10 », sans tenir compte des accents ni de la casse. */
    val naturalOrder: Comparator<String> = Comparator { a, b -> naturalCompare(a, b) }

    private fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val si = i
                val sj = j
                while (i < a.length && !a[i].isDigit()) i++
                while (j < b.length && !b[j].isDigit()) j++
                val c = collator.compare(a.substring(si, i), b.substring(sj, j))
                if (c != 0) return c
            }
        }
        return (a.length - i) - (b.length - j)
    }

    fun isHidden(f: File) = f.name.startsWith(".")

    /** Contenu d'un dossier (sans la corbeille), ou liste vide si illisible. */
    fun list(dir: File, showHidden: Boolean): List<File> =
        (dir.listFiles() ?: emptyArray()).filter { (showHidden || !isHidden(it)) && it.name != TRASH_DIR }

    fun sort(files: List<File>, sort: Sort, sizes: (File) -> Long = { it.length() }): List<File> =
        sortEntries(files.map { Entry.of(it) }, sort, sizes).map { it.file }

    /** Ce qui sert à trier, lu une seule fois par élément. */
    private class Key(val e: Entry, val size: Long, val base: String, val ext: String)

    /**
     * Tri d'éléments déjà lus : le disque n'est plus consulté à chaque comparaison (très lent sur un gros dossier,
     * et un fichier qui changeait pendant le tri, comme un téléchargement, pouvait faire planter l'appli).
     */
    fun sortEntries(entries: List<Entry>, sort: Sort, sizes: (File) -> Long = { 0 }): List<Entry> {
        val keys = entries.map { e ->
            val (base, ext) = splitName(e.name, e.isDir)
            Key(e, if (e.isDir) (if (sort.by == SortBy.SIZE) sizes(e.file) else 0) else e.size, base, ext)
        }
        val base: Comparator<Key> = when (sort.by) {
            // Le nom d'abord, l'extension ensuite : « photo.jpg » avant « photo (1).jpg »
            SortBy.NAME -> Comparator { a, b -> naturalCompare(a.base, b.base).takeIf { it != 0 } ?: naturalCompare(a.ext, b.ext) }
            SortBy.DATE -> compareBy<Key> { it.e.modified }.thenComparator { a, b -> naturalCompare(a.e.name, b.e.name) }
            SortBy.SIZE -> compareBy<Key> { it.size }.thenComparator { a, b -> naturalCompare(a.e.name, b.e.name) }
            SortBy.TYPE -> compareBy<Key> { Kinds.extension(it.e.name) }.thenComparator { a, b -> naturalCompare(a.e.name, b.e.name) }
        }
        val ordered = if (sort.descending) base.reversed() else base
        val cmp = if (sort.foldersFirst) compareBy<Key> { !it.e.isDir }.then(ordered) else ordered
        return keys.sortedWith(cmp).map { it.e }
    }

    /** Sépare « photo.tar.gz » en (« photo », « .tar.gz ») ; les dossiers n'ont pas d'extension. */
    fun splitName(name: String, isDir: Boolean): Pair<String, String> {
        if (isDir) return name to ""
        val lower = name.lowercase(Locale.ROOT)
        listOf(".tar.gz", ".tar.xz", ".tar.bz2").firstOrNull { lower.endsWith(it) && name.length > it.length }?.let {
            return name.dropLast(it.length) to name.takeLast(it.length)
        }
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    /** Nom libre dans [dir] : « nom », sinon « nom (1) », « nom (2) »… */
    fun uniqueTarget(dir: File, name: String, isDir: Boolean): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val (base, ext) = splitName(name, isDir)
        // « nom (3) » devient « nom (4) » plutôt que « nom (3) (1) »
        val m = Regex("""^(.*) \((\d+)\)$""").find(base)
        val stem = m?.groupValues?.get(1) ?: base
        var n = m?.groupValues?.get(2)?.toIntOrNull()?.plus(1) ?: 1
        while (true) {
            val f = File(dir, "$stem ($n)$ext")
            if (!f.exists()) return f
            n++
        }
    }

    /** Erreur de nom (null si le nom est valable). */
    fun nameError(name: String): String? = when {
        name.isBlank() -> "Le nom est vide."
        name == "." || name == ".." -> "Ce nom n'est pas autorisé."
        name.any { it == '/' || it == '\u0000' } -> "Le caractère « / » n'est pas autorisé."
        name.toByteArray().size > 255 -> "Le nom est trop long."
        else -> null
    }

    /** [child] est [parent] lui-même ou se trouve dedans (pour refuser de copier un dossier dans lui-même). */
    fun isInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath
        val p = parent.canonicalPath
        return c == p || c.startsWith(if (p.endsWith("/")) p else "$p/")
    }

    fun isSymlink(f: File) = runCatching { Files.isSymbolicLink(f.toPath()) }.getOrDefault(false)

    /** Taille totale (les liens symboliques ne sont pas suivis). */
    fun size(f: File, cancelled: () -> Boolean = { false }): Long {
        if (isSymlink(f)) return 0
        if (!f.isDirectory) return f.length()
        var total = 0L
        val stack = ArrayDeque<File>().apply { add(f) }
        while (stack.isNotEmpty() && !cancelled()) {
            (stack.removeLast().listFiles() ?: continue).forEach {
                if (isSymlink(it)) return@forEach
                if (it.isDirectory) stack.add(it) else total += it.length()
            }
        }
        return total
    }

    /** (nombre de fichiers, nombre de dossiers) contenus, récursivement. */
    fun count(f: File): Pair<Int, Int> {
        if (!f.isDirectory) return 1 to 0
        var files = 0
        var dirs = 0
        val stack = ArrayDeque<File>().apply { add(f) }
        while (stack.isNotEmpty()) {
            (stack.removeLast().listFiles() ?: continue).forEach {
                if (isSymlink(it)) return@forEach
                if (it.isDirectory) { dirs++; stack.add(it) } else files++
            }
        }
        return files to dirs
    }

    /** Supprime un fichier ou un dossier entier (un lien symbolique est retiré, pas sa cible). */
    fun deleteRecursive(f: File): Boolean {
        if (isSymlink(f)) return f.delete()
        if (f.isDirectory) f.listFiles()?.forEach { deleteRecursive(it) }
        return f.delete() || !f.exists(LinkOption.NOFOLLOW_LINKS)
    }

    private fun File.exists(@Suppress("SameParameterValue") opt: LinkOption) = Files.exists(toPath(), opt)

    /**
     * Copie un fichier par blocs, avec progression ; [cancelled] est consulté régulièrement.
     * En cas d'erreur ou d'annulation, la copie partielle est supprimée. Garde la date de modification.
     */
    fun copyFile(src: File, dst: File, onBytes: (Long) -> Unit, cancelled: () -> Boolean) {
        dst.parentFile?.mkdirs()
        try {
            src.inputStream().use { input ->
                dst.outputStream().use { output ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        if (cancelled()) throw CancelledException()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        onBytes(n.toLong())
                    }
                    output.fd.sync()
                }
            }
            dst.setLastModified(src.lastModified())
        } catch (t: Throwable) {
            dst.delete()
            throw t
        }
    }

    /** Message clair pour les erreurs d'écriture courantes. */
    fun explain(t: Throwable): String {
        val m = t.message.orEmpty()
        return when {
            "ENOSPC" in m -> "plus assez de place sur ce stockage"
            "EFBIG" in m -> "fichier trop gros pour ce stockage (4 Go au plus)"
            "EROFS" in m -> "ce stockage est en lecture seule"
            "EACCES" in m || "EPERM" in m -> "Android refuse l'accès à cet emplacement"
            else -> m.ifBlank { "erreur" }
        }
    }

    class CancelledException : IOException("Annulé")

    /** Taille lisible : « 1,4 Mo ». */
    fun formatSize(bytes: Long): String {
        if (bytes < 1000) return "$bytes o"
        val units = listOf("Ko", "Mo", "Go", "To")
        var v = bytes.toDouble()
        var i = -1
        while (v >= 1000 && i < units.lastIndex) { v /= 1000; i++ }
        return if (v >= 100) "%.0f %s".format(Locale.FRENCH, v, units[i]) else "%.1f %s".format(Locale.FRENCH, v, units[i])
    }
}
