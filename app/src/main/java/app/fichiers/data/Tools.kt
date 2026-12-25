package app.fichiers.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/** Recherche de doublons : même taille, puis même empreinte partielle, puis même SHA-256 complet. */
object Duplicates {

    private const val PART = 16 * 1024

    /** Empreintes déjà calculées (chemin, taille, date) : une nouvelle analyse ne relit que ce qui a changé. */
    private val known = java.util.concurrent.ConcurrentHashMap<String, String>()

    private inline fun cached(kind: String, f: File, compute: () -> String): String {
        val key = "$kind|${f.path}|${f.length()}|${f.lastModified()}"
        return known[key] ?: compute().also { known[key] = it }
    }

    /**
     * Groupes de fichiers identiques (au moins 2 par groupe), du plus « gaspilleur » au moins.
     * [onProgress] (traités, à traiter) ; [cancelled] arrête proprement.
     */
    fun find(
        files: List<File>,
        minSize: Long = 1,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false },
    ): List<List<File>> {
        val bySize = files.asSequence().filter { it.isFile && it.length() >= minSize }
            .distinctBy { it.canonicalPath }.groupBy { it.length() }.values.filter { it.size > 1 }
        val total = bySize.sumOf { it.size }
        var done = 0
        val result = mutableListOf<List<File>>()
        for (group in bySize) {
            if (cancelled()) break
            val byPartial = group.groupBy { runCatching { cached("p", it) { partialHash(it) } }.getOrNull() }.filterKeys { it != null }.values.filter { it.size > 1 }
            for (candidates in byPartial) {
                if (cancelled()) break
                // Petits fichiers : l'empreinte partielle couvre déjà tout le contenu
                val same = if (candidates.first().length() <= 2L * PART) listOf(candidates)
                else candidates.groupBy { runCatching { cached("c", it) { fullHash(it, cancelled) } }.getOrNull() }.filterKeys { it != null }.values.filter { it.size > 1 }
                result += same
            }
            done += group.size
            onProgress(done, total)
        }
        return result.sortedByDescending { g -> g.first().length() * (g.size - 1) }
    }

    fun partialHash(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { raf ->
            val len = raf.length()
            val buf = ByteArray(PART)
            val n1 = raf.read(buf, 0, minOf(PART.toLong(), len).toInt())
            if (n1 > 0) md.update(buf, 0, n1)
            if (len > 2L * PART) {
                raf.seek(len - PART)
                val n2 = raf.read(buf, 0, PART)
                if (n2 > 0) md.update(buf, 0, n2)
            } else if (len > PART) {
                val n2 = raf.read(buf, 0, (len - PART).toInt())
                if (n2 > 0) md.update(buf, 0, n2)
            }
        }
        return md.digest().toHex()
    }

    fun fullHash(f: File, cancelled: () -> Boolean = { false }, algorithm: String = "SHA-256"): String {
        val md = MessageDigest.getInstance(algorithm)
        f.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                if (cancelled()) throw IOException("Annulé")
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}

/** Dossiers vides (rien dedans, ou seulement d'autres dossiers vides). */
object EmptyFolders {
    /** Toujours vide au moment de supprimer ? (un fichier a pu y arriver depuis l'analyse) */
    fun isEmpty(dir: File): Boolean = dir.listFiles()?.all { !Fs.isSymlink(it) && it.isDirectory && isEmpty(it) } == true

    fun find(root: File, cancelled: () -> Boolean = { false }): List<File> {
        val out = mutableListOf<File>()
        fun visit(dir: File): Boolean { // vrai si [dir] est vide
            if (cancelled()) return false
            val children = dir.listFiles() ?: return false
            var empty = true
            for (c in children) {
                if (Fs.isSymlink(c)) { empty = false; continue }
                if (c.isDirectory) {
                    if (c.name == Fs.TRASH_DIR || (dir == root && c.name == "Android")) { empty = false; continue }
                    if (!visit(c)) empty = false
                } else empty = false
            }
            if (empty && dir != root) out += dir
            return empty
        }
        visit(root)
        // Ne garder que les plus hauts : supprimer « A » supprime aussi « A/B »
        return out.filter { f -> out.none { other -> other != f && Fs.isInside(f, other) } }.sortedBy { it.path }
    }
}

/** Renommage de plusieurs fichiers d'un coup. */
sealed interface RenameRule {
    /** Remplacer un texte par un autre dans le nom (sans l'extension). */
    data class Replace(val find: String, val with: String, val ignoreCase: Boolean = true) : RenameRule
    /** Ajouter avant et/ou après le nom (avant l'extension). */
    data class Affix(val prefix: String, val suffix: String) : RenameRule
    /** « Vacances 01 », « Vacances 02 »… dans l'ordre donné. */
    data class Numbered(val base: String, val start: Int = 1, val digits: Int = 2) : RenameRule
    data class Case(val upper: Boolean) : RenameRule
}

object BatchRename {

    fun newName(f: File, rule: RenameRule, index: Int): String {
        val (base, ext) = Fs.splitName(f.name, f.isDirectory)
        return when (rule) {
            is RenameRule.Replace -> if (rule.find.isEmpty()) f.name else base.replace(rule.find, rule.with, rule.ignoreCase) + ext
            is RenameRule.Affix -> rule.prefix + base + rule.suffix + ext
            is RenameRule.Numbered -> "${rule.base.trimEnd()} ${(rule.start + index).toString().padStart(rule.digits, '0')}".trim() + ext
            is RenameRule.Case -> (if (rule.upper) base.uppercase() else base.lowercase()) + ext
        }
    }

    /** Aperçu : (fichier, nouveau nom, problème éventuel). */
    fun preview(files: List<File>, rule: RenameRule): List<Triple<File, String, String?>> {
        val names = files.mapIndexed { i, f -> f to newName(f, rule, i) }
        // Le stockage d'Android ne distingue pas majuscules et minuscules : « Plage.jpg » et « plage.jpg » sont le même fichier
        fun key(s: String) = s.lowercase(Locale.ROOT)
        val count = names.groupingBy { (f, n) -> f.parent to key(n) }.eachCount()
        val leaving = files.mapTo(HashSet()) { key(it.path) }
        return names.map { (f, n) ->
            val problem = Fs.nameError(n)
                ?: if ((count[f.parent to key(n)] ?: 0) > 1) "Deux fichiers auraient le même nom" else null
                ?: File(f.parentFile, n).let { t -> if (t.name != f.name && t.exists() && key(t.path) !in leaving) "« $n » existe déjà" else null }
            Triple(f, n, problem)
        }
    }

    /** Applique le renommage en deux temps (noms provisoires) pour permettre les échanges A↔B. */
    fun apply(files: List<File>, rule: RenameRule): List<File> {
        val plan = preview(files, rule)
        plan.firstOrNull { it.third != null }?.let { throw IOException(it.third) }
        val moves = plan.filter { it.first.name != it.second }
        val temps = mutableListOf<File>()
        for ((f, _, _) in moves) {
            val tmp = File(f.parentFile, ".renommage-${System.nanoTime()}-${f.name}")
            if (!f.renameTo(tmp)) {
                temps.forEachIndexed { j, t -> t.renameTo(moves[j].first) }
                throw IOException("impossible de renommer ${f.name}")
            }
            temps += tmp
        }
        val done = mutableListOf<File>()
        moves.forEachIndexed { i, (f, n, _) ->
            val target = File(f.parentFile, n)
            // Renommer sur un fichier existant l'effacerait
            if (target.exists() || !temps[i].renameTo(target)) {
                // Échec : tous retrouvent leur ancien nom (en repassant par le provisoire, pour les échanges A↔B)
                for (j in 0 until i) done[j].renameTo(temps[j])
                for (j in moves.indices) if (!moves[j].first.exists()) temps[j].renameTo(moves[j].first)
                throw IOException("impossible de renommer ${f.name}")
            }
            done += target
        }
        return done + plan.filter { it.first.name == it.second }.map { it.first }
    }
}
