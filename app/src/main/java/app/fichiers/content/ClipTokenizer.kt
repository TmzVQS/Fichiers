package app.fichiers.content

import org.json.JSONObject
import java.text.Normalizer

/**
 * Découpage du texte pour CLIP (BPE au niveau des octets, comme le modèle d'origine) :
 * minuscules, mots et ponctuation, fusions apprises, « </w> » en fin de mot, puis
 * début (49406) et fin (49407) de texte, sur 77 positions.
 */
class ClipTokenizer(private val vocab: Map<String, Int>, merges: List<String>) {

    private val ranks: Map<Pair<String, String>, Int> = merges.withIndex().associate { (i, m) ->
        val sp = m.indexOf(' ')
        (m.substring(0, sp) to m.substring(sp + 1)) to i
    }
    private val cache = HashMap<String, List<String>>()

    /** Octet → caractère « visible » (table de GPT-2/CLIP). */
    private val byteEncoder: Map<Int, Char> = run {
        val bs = (('!'.code..'~'.code) + ('¡'.code..'¬'.code) + ('®'.code..'ÿ'.code)).toMutableList()
        val cs = bs.toMutableList()
        var n = 0
        for (b in 0..255) if (b !in bs) { bs += b; cs += 256 + n; n++ }
        bs.indices.associate { bs[it] to cs[it].toChar() }
    }

    private val pattern = Regex("""<\|startoftext\|>|<\|endoftext\|>|'s|'t|'re|'ve|'m|'ll|'d|[\p{L}]+|[\p{N}]|[^\s\p{L}\p{N}]+""", RegexOption.IGNORE_CASE)

    fun encode(text: String, length: Int = CONTEXT): LongArray {
        val clean = Normalizer.normalize(text, Normalizer.Form.NFC).replace(Regex("\\s+"), " ").trim().lowercase()
        val ids = ArrayList<Int>()
        ids += START
        for (m in pattern.findAll(clean)) {
            val token = m.value.toByteArray(Charsets.UTF_8).map { byteEncoder[it.toInt() and 0xFF]!! }.joinToString("")
            for (piece in bpe(token)) ids += vocab[piece] ?: continue
        }
        // Texte trop long : on coupe, en gardant la fin de texte
        if (ids.size > length - 1) while (ids.size > length - 1) ids.removeAt(ids.lastIndex)
        ids += END
        return LongArray(length) { i -> if (i < ids.size) ids[i].toLong() else 0L }
    }

    private fun bpe(token: String): List<String> {
        cache[token]?.let { return it }
        var word = token.dropLast(1).map { it.toString() } + (token.last().toString() + "</w>")
        while (word.size > 1) {
            var best: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val r = ranks[word[i] to word[i + 1]] ?: continue
                if (r < bestRank) { bestRank = r; best = word[i] to word[i + 1] }
            }
            val (a, b) = best ?: break
            val merged = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == a && word[i + 1] == b) { merged += a + b; i += 2 } else { merged += word[i]; i++ }
            }
            word = merged
        }
        cache[token] = word
        return word
    }

    companion object {
        const val START = 49406
        const val END = 49407
        const val CONTEXT = 77

        /** Depuis le fichier « tokenizer.json » du modèle. */
        fun fromJson(json: String): ClipTokenizer {
            val model = JSONObject(json).getJSONObject("model")
            val v = model.getJSONObject("vocab")
            val vocab = HashMap<String, Int>(v.length() * 2)
            v.keys().forEach { k -> vocab[k] = v.getInt(k) }
            val m = model.getJSONArray("merges")
            val merges = (0 until m.length()).map { i ->
                val e = m.get(i)
                if (e is String) e else (e as org.json.JSONArray).let { "${it.getString(0)} ${it.getString(1)}" }
            }
            return ClipTokenizer(vocab, merges)
        }
    }
}
