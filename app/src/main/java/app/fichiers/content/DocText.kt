package app.fichiers.content

import app.fichiers.data.Kinds
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PushbackReader
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.zip.ZipFile

/**
 * Texte des documents qui ne sont ni des images ni des PDF : txt, md, csv, html, docx, odt, xlsx, ods, pptx, odp.
 * Pur Kotlin, testable sans Android. Tout est limité (taille lue, taille décompressée, texte gardé) : un fichier
 * énorme ou piégé (« zip bomb ») coûte au plus quelques dixièmes de seconde.
 */
object DocText {

    /** Texte gardé par document : une centaine de pages. */
    const val MAX_CHARS = 200_000
    /** Lu au plus dans un fichier texte. */
    private const val MAX_PLAIN = 2 * 1024 * 1024
    /** Décompressé au plus dans un docx, xlsx… toutes parties confondues. */
    private const val MAX_UNZIPPED = 30L * 1024 * 1024

    private val PLAIN = setOf("txt", "md", "markdown", "csv")
    private val HTML = setOf("html", "htm")
    private val OFFICE = setOf("docx", "odt", "xlsx", "ods", "pptx", "odp")
    private val IMAGES = setOf("jpg", "jpeg", "jpe", "jfif", "png", "webp", "heic", "heif", "avif", "bmp")

    enum class Family { PLAIN, HTML, OFFICE, PDF, IMAGE }

    /** Façon de lire ce fichier, ou null si son contenu n'est pas analysé. */
    fun family(name: String): Family? = when (Kinds.extension(name)) {
        in PLAIN -> Family.PLAIN
        in HTML -> Family.HTML
        in OFFICE -> Family.OFFICE
        "pdf" -> Family.PDF
        in IMAGES -> Family.IMAGE
        else -> null
    }

    /** Au-delà, le fichier n'est même pas ouvert. */
    fun maxSize(f: Family): Long = when (f) {
        Family.PLAIN, Family.HTML -> 50L shl 20
        Family.OFFICE, Family.IMAGE -> 80L shl 20
        Family.PDF -> 300L shl 20
    }

    /** Texte de [file], ou null s'il est illisible. */
    fun read(file: File, family: Family): String? = when (family) {
        Family.PLAIN -> decode(head(file))?.take(MAX_CHARS)
        Family.HTML -> decode(head(file))?.let { Markup.html(it.reader(), MAX_CHARS) }
        Family.OFFICE -> office(file)
        else -> null
    }

    private fun head(f: File): ByteArray = f.inputStream().use { i ->
        val buf = ByteArray(minOf(f.length(), MAX_PLAIN.toLong()).toInt())
        var n = 0
        while (n < buf.size) { val r = i.read(buf, n, buf.size - n); if (r < 0) break; n += r }
        if (n == buf.size) buf else buf.copyOf(n)
    }

    /** UTF-8 ou UTF-16 (avec sa marque), sinon l'ancien codage de Windows ; null si ce n'est pas du texte. */
    fun decode(b: ByteArray): String? {
        fun at(i: Int) = if (i < b.size) b[i].toInt() and 255 else -1
        if (at(0) == 0xFF && at(1) == 0xFE) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        if (b.any { it.toInt() == 0 }) return null
        val from = if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) 3 else 0
        val out = CharBuffer.allocate(b.size)
        val r = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b, from, b.size - from), out, false) // « false » : un caractère coupé à la fin est permis
        if (!r.isError) return out.flip().toString()
        val s = String(b, Charset.forName("windows-1252"))
        // Des octets au hasard donnent plein de caractères de commande
        return s.takeIf { t -> t.count { it < ' ' && it != '\n' && it != '\r' && it != '\t' && it != '\u000C' } * 100 <= t.length }
    }

    // ------------------------------------------------------------------ docx, odt, xlsx…

    private fun office(file: File): String? = try {
        ZipFile(file).use { zip ->
            val names = ArrayList<String>()
            val all = zip.entries()
            while (all.hasMoreElements() && names.size < 20_000) names += all.nextElement().name
            // Une forme comme « slide12.xml » se range par numéro
            fun numbered(prefix: String) = names.filter { it.startsWith(prefix) && it.endsWith(".xml") && '/' !in it.removePrefix(prefix) }
                .sortedBy { n -> n.filter { it.isDigit() }.take(9).toIntOrNull() ?: 0 }.take(300)
            val parts = when {
                "content.xml" in names -> listOf("content.xml")
                "word/document.xml" in names -> listOf("word/document.xml") + numbered("word/header") + numbered("word/footer") + listOf("word/footnotes.xml").filter { it in names }
                "ppt/presentation.xml" in names -> numbered("ppt/slides/slide")
                else -> listOf("xl/sharedStrings.xml").filter { it in names } + numbered("xl/worksheets/sheet")
            }
            if (parts.isEmpty()) return null
            val out = StringBuilder()
            var left = MAX_UNZIPPED
            for (p in parts) {
                if (left <= 0 || out.length >= MAX_CHARS) break
                val entry = zip.getEntry(p) ?: continue
                val input = Limited(zip.getInputStream(entry), left)
                // Une partie abîmée n'empêche pas de garder les autres
                try { out.append(Markup.xml(input.reader().buffered(), MAX_CHARS - out.length, sheet = p.startsWith("xl/worksheets"))).append('\n') }
                catch (_: IOException) { }
                left = input.left
            }
            out.toString()
        }
    } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }

    /** S'arrête net après [left] octets : la taille annoncée par l'archive n'est jamais crue. */
    private class Limited(private val inner: InputStream, var left: Long) : InputStream() {
        override fun read(): Int { if (left <= 0) return -1; return inner.read().also { if (it >= 0) left-- } }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            return inner.read(b, off, minOf(len.toLong(), left).toInt()).also { if (it > 0) left -= it }
        }
        override fun close() = inner.close()
    }

    // ------------------------------------------------------------------ Mise au propre

    /** Texte tel qu'il est rangé dans l'index : caractères simples (« ﬁ » → « fi », « œ » → « oe »), blancs réduits. */
    fun tidy(text: String): String {
        val s = Normalizer.normalize(text.take(MAX_CHARS), Normalizer.Form.NFKC)
        val out = StringBuilder(s.length)
        var blank = 0 // 1 : espace, 2 : retour à la ligne
        for (c in s) {
            if (c.isWhitespace() || c < ' ' || c == '\u007F' || c == '\uFFFE' || c == '\uFFFD') { blank = maxOf(blank, if (c == '\n') 2 else 1); continue }
            // Césure invisible et espaces de largeur nulle : rien
            if (c == '\u00AD' || c == '\u200B' || c == '\uFEFF') continue
            if (blank > 0 && out.isNotEmpty()) out.append(if (blank == 2) '\n' else ' ')
            blank = 0
            when (c) { 'œ' -> out.append("oe"); 'Œ' -> out.append("OE"); 'æ' -> out.append("ae"); 'Æ' -> out.append("AE"); else -> out.append(c) }
        }
        return out.toString()
    }
}

/** Retire les balises d'un texte HTML ou XML au fil de la lecture, sans jamais développer d'entité définie par le fichier. */
object Markup {

    /** Balises HTML qui ne coupent pas un mot : « <b>F</b>acture ». */
    private val INLINE = setOf("b", "i", "em", "strong", "span", "a", "u", "s", "font", "small", "sup", "sub", "mark", "wbr", "code", "big")
    private val HTML_SKIP = setOf("script", "style", "template", "noscript")
    /** Texte supprimé (suivi des modifications) et champs calculés de Word. */
    private val XML_SKIP = setOf("w:delText", "w:instrText", "office:annotation")
    /** Dans un docx, un mot est souvent coupé en plusieurs morceaux : seules ces balises séparent. */
    private val XML_BREAK = setOf("w:p", "w:tab", "w:br", "w:tc", "text:p", "text:h", "text:tab", "text:s", "text:line-break",
        "table:table-cell", "a:p", "a:br", "si", "c", "row")

    private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "euro" to "€",
        "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "euml" to "ë", "agrave" to "à", "acirc" to "â", "ccedil" to "ç", "ocirc" to "ô",
        "ugrave" to "ù", "ucirc" to "û", "icirc" to "î", "iuml" to "ï", "oelig" to "œ", "Eacute" to "É", "Egrave" to "È", "Agrave" to "À",
        "Ccedil" to "Ç", "rsquo" to "’", "lsquo" to "‘", "laquo" to "«", "raquo" to "»", "ndash" to "–", "mdash" to "—", "hellip" to "…", "deg" to "°")

    fun html(r: Reader, max: Int): String = strip(r, max, html = true, sheet = false)

    /** [sheet] : feuille de tableur ; les numéros renvoyant à la liste des textes (« t="s" ») et les formules sont passés. */
    fun xml(r: Reader, max: Int, sheet: Boolean = false): String = strip(r, max, html = false, sheet = sheet)

    private fun strip(source: Reader, max: Int, html: Boolean, sheet: Boolean): String {
        val r = PushbackReader(source, 1)
        val out = StringBuilder()
        val tag = StringBuilder()
        var skip: String? = null
        var linked = false // cellule qui renvoie à la liste des textes
        while (out.length < max) {
            val c = r.read()
            if (c < 0) break
            if (c != '<'.code) {
                if (skip == null) { if (c == '&'.code) entity(r, out) else out.append(c.toChar()) }
                continue
            }
            // « 5 < 6 » n'ouvre pas de balise
            val next = r.read()
            if (next < 0) break
            r.unread(next)
            if (!(next.toChar().isLetter() || next == '/'.code || next == '!'.code || next == '?'.code)) { if (skip == null && html) out.append('<'); continue }
            // Balise : nom et débuts d'attributs seulement ; une balise sans fin est lue mais pas gardée
            tag.setLength(0)
            var quote = 0
            while (true) {
                val t = r.read()
                if (t < 0) break
                // Dans un script, « a<b » n'est pas une balise : on repart du prochain « < »
                if (skip != null) { if (t == '>'.code) break; if (t == '<'.code) tag.setLength(0) else roll(tag, t); continue }
                if (quote == 0 && t == '>'.code) { if (tag.startsWith("!--") && !(tag.endsWith("--") && tag.length >= 5)) { roll(tag, t); continue }; break }
                if (!tag.startsWith("!") && tag.isNotEmpty()) { if (quote == 0 && (t == '"'.code || t == '\''.code)) quote = t else if (t == quote) quote = 0 }
                roll(tag, t)
            }
            val closing = tag.startsWith("/")
            val self = tag.endsWith("/")
            var name = tag.substring(if (closing) 1 else 0).takeWhile { !it.isWhitespace() && it != '/' && it != '>' }
            if (html) name = name.lowercase()
            if (skip != null) { if (closing && name == skip) skip = null; continue }
            if (name.startsWith("!") || name.startsWith("?")) continue
            if (html) {
                if (name in HTML_SKIP && !closing && !self) skip = name
                if (name !in INLINE) out.append(if (name == "td" || name == "th") ' ' else '\n')
            } else {
                if (sheet) {
                    if (name == "c" && !closing) linked = tag.contains("t=\"s\"")
                    if (!closing && !self && (name == "f" || (name == "v" && linked) || name == "oddHeader" || name == "oddFooter")) skip = name
                }
                if (name in XML_SKIP && !closing && !self) skip = name
                if (name in XML_BREAK) out.append(if (name == "w:tab" || name == "text:s" || name == "text:tab" || name == "c") ' ' else '\n')
            }
        }
        return out.toString()
    }

    /** Garde le début (nom, attributs) et la fin (« -- », « / ») d'une balise, quelle que soit sa longueur. */
    private fun roll(tag: StringBuilder, c: Int) {
        if (tag.length >= 400) { tag.deleteCharAt(390) }
        tag.append(c.toChar())
    }

    private fun entity(r: PushbackReader, out: StringBuilder) {
        val name = StringBuilder()
        while (name.length < 10) {
            val c = r.read()
            if (c < 0) break
            if (c == ';'.code) {
                val s = name.toString()
                val code = when {
                    s.startsWith("#x") || s.startsWith("#X") -> s.drop(2).toIntOrNull(16)
                    s.startsWith("#") -> s.drop(1).toIntOrNull()
                    else -> null
                }
                if (code != null) { if (Character.isValidCodePoint(code) && code >= 32 && code !in 0xD800..0xDFFF) out.appendCodePoint(code) else out.append(' ') }
                else out.append(ENTITIES[s] ?: " ")
                return
            }
            // « A & B » écrit sans codage
            if (!(c.toChar().isLetterOrDigit() || c == '#'.code)) { r.unread(c); out.append('&').append(name); return }
            name.append(c.toChar())
        }
        out.append('&').append(name)
    }
}
