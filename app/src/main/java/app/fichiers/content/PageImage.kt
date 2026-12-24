package app.fichiers.content

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Image en niveaux de gris, un octet par point (une page entière ne prend que quelques Mo). */
class Gray(val px: ByteArray, val w: Int, val h: Int) {
    operator fun get(x: Int, y: Int) = px[y * w + x].toInt() and 255
}

/**
 * Prépare une photo ou une page scannée pour la lecture du texte. Pur Kotlin, testable sans Android :
 *  - dire vite si l'image contient des lignes de texte (une photo de vacances n'est pas lue pour rien) ;
 *  - trouver de combien elle est penchée, ou couchée, et la redresser ;
 *  - égaliser l'éclairage (ombre d'une photo prise à la main).
 */
object PageImage {

    /** Les lignes de l'image montent ou descendent de [angle] degrés (entre -90 et 90) ; [letters] : signes trouvés. */
    data class Lines(val angle: Float, val letters: Int, val score: Float)

    /** Taille (carré équivalent) de l'image réduite sur laquelle on cherche des lignes : le texte y reste visible. */
    private const val LOOK = 1130.0
    private const val MIN_LETTERS = 14
    private const val MIN_SCORE = 1.45f

    /** Lignes de texte de l'image, ou null si elle n'en a pas l'air. */
    fun findLines(g: Gray): Lines? = measure(g)?.takeIf { it.letters >= MIN_LETTERS && it.score >= MIN_SCORE }

    internal fun measure(g: Gray): Lines? {
        val small = shrink(g, ceil(sqrt(g.w.toDouble() * g.h) / LOOK).toInt().coerceAtLeast(1))
        val marks = letters(small)
        if (marks.size < MIN_LETTERS) return null
        val height = marks.map { it[2] }.sorted()[marks.size / 2].coerceAtLeast(4f)
        // Le bon angle est celui où les signes s'empilent en lignes nettes, séparées par du vide
        fun score(deg: Float): Float {
            val a = Math.toRadians(deg.toDouble())
            val s = sin(a).toFloat(); val c = cos(a).toFloat()
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (m in marks) { val y = m[1] * c - m[0] * s; if (y < lo) lo = y; if (y > hi) hi = y }
            val step = height / 2
            val bins = IntArray(((hi - lo) / step).toInt() + 2)
            for (m in marks) bins[((m[1] * c - m[0] * s - lo) / step).toInt()]++
            var sum = 0.0
            // Deux cases voisines ensemble : une ligne à cheval sur deux cases compte autant
            for (i in 0 until bins.size - 1) { val n = (bins[i] + bins[i + 1]).toDouble(); sum += n * n }
            return (sum * bins.size / (4.0 * marks.size * marks.size)).toFloat()
        }
        var best = 0f; var top = -1f
        val all = FloatArray(180)
        for (d in -90 until 90) { val v = score(d.toFloat()); all[d + 90] = v; if (v > top) { top = v; best = d.toFloat() } }
        val coarse = best
        var f = -1f
        while (f <= 1f) { val v = score(coarse + f); if (v > top) { top = v; best = coarse + f }; f += 0.2f }
        // Par rapport aux autres angles : un amas de feuillage est aussi « net » dans tous les sens
        val usual = all.sorted()[90].coerceAtLeast(1f)
        if (best > 90) best -= 180 else if (best < -90) best += 180
        return Lines(best, marks.size, top / usual)
    }

    /** Taches d'encre de la taille d'une lettre : (x du centre, y du bas, hauteur). */
    private fun letters(g: Gray): List<FloatArray> {
        val w = g.w; val h = g.h
        val ink = inkOf(g)
        val out = ArrayList<FloatArray>()
        val stack = IntArray(4096)
        val max = (minOf(w, h) / 13).coerceIn(12, 120)
        for (start in ink.indices) {
            if (!ink[start]) continue
            var x0 = w; var x1 = 0; var y0 = h; var y1 = 0; var n = 0; var top = 0; var lost = false
            stack[top++] = start; ink[start] = false
            while (top > 0) {
                val i = stack[--top]; val x = i % w; val y = i / w
                n++
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx; val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                    val j = ny * w + nx
                    if (ink[j]) { ink[j] = false; if (top < stack.size) stack[top++] = j else lost = true }
                }
            }
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
            if (lost || maxOf(bw, bh) < 4 || maxOf(bw, bh) > max || n < 6) continue
            // Une lettre remplit une partie de sa case : ni un trait, ni un nuage de points
            if (minOf(bw, bh) * 12 < maxOf(bw, bh) || n * 8 < bw * bh) continue
            out += floatArrayOf((x0 + x1) / 2f, (y0 + y1) / 2f, minOf(maxOf(bw, bh), 60).toFloat())
            if (out.size >= 6000) break
        }
        return out
    }

    /** Points nettement plus sombres que leur voisinage. */
    private fun inkOf(g: Gray): BooleanArray {
        val ink = BooleanArray(g.w * g.h)
        around(g) { i, v, mean -> ink[i] = v * 100 < mean * 80 }
        return ink
    }

    /** Fond sombre, texte clair (thème sombre) : image en négatif, pour que l'encre soit toujours foncée. */
    fun darkOnLight(g: Gray): Gray {
        val count = IntArray(256)
        var i = 0
        while (i < g.px.size) { count[g.px[i].toInt() and 255]++; i += 7 }
        var seen = 0; var median = 0
        val half = (g.px.size + 6) / 7 / 2
        while (median < 255) { seen += count[median]; if (seen > half) break; median++ }
        if (median >= 90) return g
        return Gray(ByteArray(g.px.size) { k -> (255 - (g.px[k].toInt() and 255)).toByte() }, g.w, g.h)
    }

    /** Papier blanc partout : chaque point est comparé à la clarté moyenne autour de lui. */
    fun level(g: Gray): Gray {
        val out = ByteArray(g.px.size)
        around(g) { i, v, mean -> out[i] = (v * 250 / mean).coerceAtMost(255).toByte() }
        return Gray(out, g.w, g.h)
    }

    /** Appelle [use] (position, clarté, clarté moyenne autour) pour chaque point. */
    private inline fun around(g: Gray, use: (Int, Int, Int) -> Unit) {
        val w = g.w; val h = g.h
        val r = (minOf(w, h) / 45).coerceIn(8, 60)
        val col = IntArray(w)
        for (y in 0 until minOf(r, h)) for (x in 0 until w) col[x] += g[x, y]
        for (y in 0 until h) {
            if (y + r < h) for (x in 0 until w) col[x] += g[x, y + r]
            if (y - r - 1 >= 0) for (x in 0 until w) col[x] -= g[x, y - r - 1]
            val rows = minOf(h - 1, y + r) - maxOf(0, y - r) + 1
            var sum = 0L
            for (x in 0 until minOf(r, w)) sum += col[x]
            for (x in 0 until w) {
                if (x + r < w) sum += col[x + r]
                if (x - r - 1 >= 0) sum -= col[x - r - 1]
                val n = rows * (minOf(w - 1, x + r) - maxOf(0, x - r) + 1)
                use(y * w + x, g[x, y], (sum / n).toInt().coerceAtLeast(1))
            }
        }
    }

    /** Image réduite [k] fois (moyenne des points). */
    fun shrink(g: Gray, k: Int): Gray {
        if (k <= 1) return g
        val w = (g.w / k).coerceAtLeast(1); val h = (g.h / k).coerceAtLeast(1)
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0; var n = 0
            for (yy in y * k until minOf(g.h, y * k + k)) for (xx in x * k until minOf(g.w, x * k + k)) { s += g[xx, yy]; n++ }
            out[y * w + x] = (s / n).toByte()
        }
        return Gray(out, w, h)
    }

    /** Redresse l'image penchée de [deg] degrés (l'image grandit au besoin, bords blancs). */
    fun rotate(g: Gray, deg: Float): Gray {
        if (abs(deg) < 0.15f) return g
        val a = Math.toRadians(deg.toDouble())
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val w = ceil(abs(g.w * c) + abs(g.h * s) - 0.01f).toInt().coerceAtLeast(1)
        val h = ceil(abs(g.w * s) + abs(g.h * c) - 0.01f).toInt().coerceAtLeast(1)
        val out = ByteArray(w * h) { -1 }
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x + 0.5f - w / 2f; val dy = y + 0.5f - h / 2f
            val sx = dx * c - dy * s + g.w / 2f - 0.5f
            val sy = dx * s + dy * c + g.h / 2f - 0.5f
            val x0 = floor(sx).toInt(); val y0 = floor(sy).toInt()
            if (x0 < 0 || y0 < 0 || x0 >= g.w || y0 >= g.h) continue
            val x1 = minOf(x0 + 1, g.w - 1); val y1 = minOf(y0 + 1, g.h - 1)
            val fx = sx - x0; val fy = sy - y0
            val v = (g[x0, y0] * (1 - fx) + g[x1, y0] * fx) * (1 - fy) + (g[x0, y1] * (1 - fx) + g[x1, y1] * fx) * fy
            out[y * w + x] = v.toInt().toByte()
        }
        return Gray(out, w, h)
    }

    /** Tête en bas. */
    fun turned(g: Gray): Gray = Gray(g.px.reversedArray(), g.w, g.h)
}
