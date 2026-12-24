package app.fichiers.content

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.CancellationSignal
import java.io.File

/** Un fichier trouvé par son contenu ; [snippet] : le passage, mots trouvés entre [Query.OPEN] et [Query.CLOSE]. */
data class Hit(val path: String, val size: Long, val modified: Long, val snippet: String)

/**
 * Index du contenu : SQLite avec recherche plein texte, sur le téléphone seulement, dans un dossier qu'Android ne
 * sauvegarde jamais. Ce qui est retiré est vraiment effacé (secure_delete, puis « optimize » de l'index des mots).
 */
class ContentIndex(private val context: Context) {

    private val file get() = File(context.noBackupFilesDir, "contenu.db")

    private inner class Helper : SQLiteOpenHelper(context, file.path, null, 1) {
        init { setWriteAheadLoggingEnabled(false) }
        override fun onConfigure(db: SQLiteDatabase) { db.rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() } }
        override fun onCreate(db: SQLiteDatabase) {
            // state : 0 = lu, 1 = rien à lire dedans (abîmé, chiffré…), 2 = le lecteur est tombé, à réessayer
            db.execSQL("CREATE TABLE docs (id INTEGER PRIMARY KEY, path TEXT NOT NULL UNIQUE, name TEXT, size INTEGER, modified INTEGER, state INTEGER, tries INTEGER, text TEXT)")
            // name : vide s'il n'y a pas de texte (docs et words disent toujours la même chose)
            // Accents et majuscules ignorés ; le texte n'est rangé qu'une fois (dans docs)
            db.execSQL("CREATE VIRTUAL TABLE words USING fts4(content=\"docs\", name, text, tokenize=unicode61 \"remove_diacritics=1\")")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            db.execSQL("DROP TABLE IF EXISTS words"); db.execSQL("DROP TABLE IF EXISTS docs"); onCreate(db)
        }
    }

    private var helper: Helper? = null
    private val db: SQLiteDatabase get() = (helper ?: Helper().also { helper = it }).writableDatabase
    /** Des mots retirés peuvent rester dans l'index jusqu'au prochain [settle] (vrai au départ : l'appli a pu être arrêtée avant). */
    private var loose = true

    private inline fun <T> SQLiteDatabase.atomic(block: SQLiteDatabase.() -> T): T {
        beginTransaction()
        try { return block().also { setTransactionSuccessful() } } finally { endTransaction() }
    }

    val exists: Boolean get() = file.exists()
    val bytes: Long get() = file.length()

    data class Known(val size: Long, val modified: Long, val state: Int, val tries: Int)

    @Synchronized
    fun known(): Map<String, Known> {
        if (!exists) return emptyMap()
        val out = HashMap<String, Known>()
        db.rawQuery("SELECT path, size, modified, state, tries FROM docs", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = Known(c.getLong(1), c.getLong(2), c.getInt(3), c.getInt(4))
        }
        return out
    }

    /** Fichiers dont le texte est dans l'index. */
    @Synchronized
    fun count(): Int = if (!exists) 0 else db.rawQuery("SELECT count(*) FROM docs WHERE text != ''", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /**
     * Range le résultat d'une lecture, sauf si le fichier a disparu ou changé pendant ce temps (parti au coffre, par exemple).
     */
    @Synchronized
    fun put(f: Scope.Found, text: String, state: Int, tries: Int) = db.atomic {
        val now = File(f.path)
        remove("path = ?", arrayOf(f.path))
        if (now.length() != f.size || now.lastModified() != f.modified || !now.exists()) return@atomic
        val id = insertOrThrow("docs", null, ContentValues().apply {
            put("path", f.path); put("name", if (text.isEmpty()) "" else now.name); put("size", f.size); put("modified", f.modified)
            put("state", state); put("tries", tries); put("text", text)
        })
        if (text.isNotEmpty()) link(id)
    }

    private fun SQLiteDatabase.link(id: Long) = execSQL("INSERT INTO words(docid, name, text) SELECT id, name, text FROM docs WHERE id = ?", arrayOf(id))
    /** À faire avant de toucher à docs : c'est là que l'index relit les mots à retirer. */
    private fun SQLiteDatabase.unlink(where: String, args: Array<String>) =
        execSQL("DELETE FROM words WHERE docid IN (SELECT id FROM docs WHERE text != '' AND $where)", args)

    private fun SQLiteDatabase.remove(where: String, args: Array<String>): Int {
        unlink(where, args)
        return delete("docs", where, args).also { if (it > 0) loose = true }
    }

    // « / » est suivi de « 0 » dans l'ordre des caractères : tout ce qui est sous le dossier, sans confondre avec « dossier2 »
    private val under = "(path = ? OR (path > ? AND path < ?))"
    private fun underArgs(p: String) = arrayOf(p, "$p/", "${p}0")

    /** Retire des fichiers, ou des dossiers avec tout leur contenu. */
    @Synchronized
    fun forget(paths: Collection<String>) {
        if (paths.isEmpty() || !exists) return
        db.atomic { paths.forEach { remove(under, underArgs(it)) } }
    }

    /** Un fichier ou un dossier a changé de place : son texte suit, sauf si [keep] refuse le nouvel endroit. */
    @Synchronized
    fun moved(old: String, new: String, keep: (File) -> Boolean) {
        if (!exists || File(old).exists()) return
        db.atomic {
            val rows = ArrayList<Triple<Long, String, Pair<Long, Long>>>()
            rawQuery("SELECT id, path, size, modified FROM docs WHERE $under", underArgs(old)).use { c ->
                while (c.moveToNext()) rows += Triple(c.getLong(0), c.getString(1), c.getLong(2) to c.getLong(3))
            }
            for ((id, path, stamp) in rows) {
                val to = File(new + path.removePrefix(old))
                // Même taille et même date : c'est bien lui, pas un autre fichier du même nom
                if (to.length() != stamp.first || to.lastModified() != stamp.second || !keep(to)) { remove("id = ?", arrayOf("$id")); continue }
                remove("path = ?", arrayOf(to.path))
                unlink("id = ?", arrayOf("$id"))
                execSQL("UPDATE docs SET path = ?, name = CASE WHEN text = '' THEN '' ELSE ? END WHERE id = ?", arrayOf(to.path, to.name, id))
                execSQL("INSERT INTO words(docid, name, text) SELECT id, name, text FROM docs WHERE id = ? AND text != ''", arrayOf(id))
            }
        }
    }

    /** Après des retraits : les mots effacés quittent vraiment le fichier de l'index. */
    @Synchronized
    fun settle() {
        if (!loose || !exists) return
        loose = false
        runCatching { db.execSQL("INSERT INTO words(words) VALUES('optimize')") }
    }

    /**
     * Fichiers contenant tous les mots de [match] (voir [Query.match]) : d'abord ceux qui les ont en entier ([whole] :
     * « edf » avant « edfg… »), puis les plus récents.
     */
    @Synchronized
    fun search(match: String, whole: String, cancel: CancellationSignal, limit: Int = 100): List<Hit> {
        if (match.isEmpty() || !exists) return emptyList()
        val rows = LinkedHashMap<Long, Hit>()
        for (m in listOf(whole, match)) if (rows.size < limit) db.rawQuery("SELECT d.id, d.path, d.size, d.modified FROM words JOIN docs d ON d.id = words.docid WHERE words MATCH ? ORDER BY d.modified DESC LIMIT $limit",
            arrayOf(m), cancel).use { c ->
            while (c.moveToNext() && rows.size < limit) rows.putIfAbsent(c.getLong(0), Hit(c.getString(1), c.getLong(2), c.getLong(3), ""))
        }
        // L'extrait relit tout le texte : seulement pour ceux qu'on montre
        if (rows.isNotEmpty()) db.rawQuery("SELECT docid, snippet(words, '${Query.OPEN}', '${Query.CLOSE}', '…', 1, 16) FROM words WHERE words MATCH ? AND docid IN (${rows.keys.joinToString(",")})",
            arrayOf(match), cancel).use { c ->
            while (c.moveToNext()) rows[c.getLong(0)]?.let { rows[c.getLong(0)] = it.copy(snippet = c.getString(1).orEmpty()) }
        }
        return rows.values.toList()
    }

    /** Efface tout, fichier compris. */
    @Synchronized
    fun erase() {
        helper?.close(); helper = null
        SQLiteDatabase.deleteDatabase(file)
    }
}
