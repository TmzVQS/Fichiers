package app.fichiers.content

import app.fichiers.data.Fs
import java.io.File

/** Ce que l'utilisateur tape, traduit pour l'index. Pur Kotlin, testable sans Android. */
object Query {

    /**
     * « facture EDF » → « facture* edf* » : tous les mots, dans n'importe quel ordre, dès leur début.
     * Un nombre ou une référence (« 128,45 », « GH-482-KT ») reste d'un seul tenant. Vide si rien d'utilisable.
     * [whole] : mots entiers seulement.
     */
    fun match(text: String, whole: Boolean = false): String {
        val words = DocText.tidy(text).lowercase().split(Regex("[\\s'’`\"]+"))
            .map { w -> w.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().split(Regex(" +")).filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }
        // « l'eau », « à payer » : une lettre seule ne sert à rien
        val useful = words.filter { it.size > 1 || it[0].length > 1 || it[0][0].isDigit() }
        // Les guillemets empêchent aussi « or », « not » ou « near » d'être pris pour des commandes
        return useful.distinct().take(12).joinToString(" ") { "\"" + it.joinToString(" ") + (if (whole) "\"" else "*\"") }
    }

    /** Extrait coupé en morceaux (texte, trouvé ou non) d'après les marques posées par l'index. */
    fun pieces(snippet: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        var found = false
        val sb = StringBuilder()
        for (c in snippet) when (c) {
            OPEN, CLOSE -> { if (sb.isNotEmpty()) out += sb.toString() to found; sb.setLength(0); found = c == OPEN }
            '\n' -> sb.append(' ')
            else -> sb.append(c)
        }
        if (sb.isNotEmpty()) out += sb.toString() to found
        return out
    }

    const val OPEN = '\u0001'
    const val CLOSE = '\u0002'
}

/** Ce qui a le droit d'être analysé. Le coffre-fort est ailleurs (dossier privé de l'appli) : il n'est jamais parcouru. */
object Scope {

    /** Un point au début du nom, à n'importe quel niveau : caché (la corbeille en fait partie). */
    fun hiddenIn(path: String) = path.contains("/.")

    /** [path] est dans un des dossiers choisis, pas caché, et d'un type lisible. */
    fun accepts(path: String, folders: Collection<String>): Boolean =
        !hiddenIn(path) && DocText.family(path.substringAfterLast('/')) != null && folders.any { path.startsWith("$it/") }

    /** Un « .nomedia » demande aux galeries d'ignorer le dossier : on fait pareil, pour tout ce qu'il contient. */
    fun quiet(file: File, folders: Collection<String>): Boolean {
        val top = folders.filter { file.path.startsWith("$it/") }.minByOrNull { it.length } ?: return true
        var d = file.parentFile
        while (d != null && d.path.length >= top.length) {
            if (File(d, ".nomedia").exists()) return true
            d = d.parentFile
        }
        return false
    }

    /** Fichiers à analyser dans [folders] : documents d'abord (rapides), puis images, les plus récents en premier. */
    fun walk(folders: Collection<String>, cancelled: () -> Boolean = { false }): List<Found> {
        val out = ArrayList<Found>()
        val seen = HashSet<String>()
        for (root in folders) {
            if (hiddenIn("$root/")) continue
            val stack = ArrayDeque<File>().apply { add(File(root)) }
            while (stack.isNotEmpty() && !cancelled()) {
                val dir = stack.removeLast()
                if (!seen.add(dir.path)) continue
                val list = dir.listFiles() ?: continue
                if (list.any { it.name == ".nomedia" }) continue
                for (f in list) {
                    if (Fs.isHidden(f)) continue
                    val family = DocText.family(f.name)
                    // Le type d'abord : pas une lecture du disque par vidéo ou musique
                    if (family == null || f.isDirectory) { if (f.isDirectory && !Fs.isSymlink(f)) stack.add(f); continue }
                    if (Fs.isSymlink(f)) continue
                    out += Found(f.path, f.length(), f.lastModified(), family)
                }
            }
        }
        return out.sortedWith(compareBy<Found> { it.family == DocText.Family.IMAGE }.thenByDescending { it.modified })
    }

    data class Found(val path: String, val size: Long, val modified: Long, val family: DocText.Family)
}
