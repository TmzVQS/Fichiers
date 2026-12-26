package app.fichiers.content

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import app.fichiers.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Le modèle qui reconnaît ce que montre une photo (MobileCLIP S0, le même que Pellicule) : 90 Mo, téléchargés une
 * seule fois et seulement si on le demande, plutôt que d'alourdir chaque mise à jour de Fichiers. Chaque fichier est
 * vérifié (empreinte) avant de servir.
 */
class VisionModel(context: Context) {

    private class Part(val name: String, val size: Long, val sha256: String)

    private val dir = File(context.noBackupFilesDir, "photos")
    val image get() = File(dir, "clip_image.onnx")
    val text get() = File(dir, "clip_text.onnx")
    val words get() = File(dir, "clip_tokenizer.json")

    /** Le moteur n'est fourni que pour les processeurs des téléphones actuels. */
    val supported = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"

    val ready: Boolean get() = supported && PARTS.all { File(dir, it.name).length() == it.size }

    /** Télécharge ce qui manque, en reprenant là où ça s'était arrêté. */
    suspend fun fetch(progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val total = PARTS.sumOf { it.size }
        var before = 0L
        for (p in PARTS) {
            val file = File(dir, p.name)
            if (file.length() != p.size) {
                val part = File(dir, p.name + ".part")
                if (part.length() > p.size) part.delete()
                if (part.length() < p.size) {
                    val from = part.length()
                    progress((before + from).toFloat() / total)
                    val request = Request.Builder().url(SOURCE + p.name).header("User-Agent", Http.userAgent).header("Accept-Encoding", "identity")
                        .apply { if (from > 0) header("Range", "bytes=$from-") }.build()
                    Http.client.newCall(request).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                        val resumed = r.code == 206
                        var done = if (resumed) from else 0L
                        FileOutputStream(part, resumed).use { out ->
                            val buf = ByteArray(128 * 1024)
                            val input = r.body.byteStream()
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                done += n
                                if (done > p.size) throw IOException("taille")
                                out.write(buf, 0, n)
                                progress((before + done).toFloat() / total)
                            }
                        }
                    }
                }
                if (part.length() != p.size) throw IOException("incomplet")
                if (sha256(part) != p.sha256) { part.delete(); throw IOException("empreinte") }
                if (!part.renameTo(file)) throw IOException("copie")
            }
            before += p.size
            progress(before.toFloat() / total)
        }
    }

    fun erase() { dir.deleteRecursively() }

    private fun sha256(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(1 shl 17); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        /** Une version figée de Pellicule : ces fichiers ne changeront plus. */
        const val SOURCE = "https://raw.githubusercontent.com/TmzVQS/Pellicule/v2.1.1/app/src/main/assets/models/"
        val PARTS = listOf(
            Part("clip_tokenizer.json", 2_224_081, "72ed5c96db5729294468543e4bc75fce14ca63f58e37300290189ba1c1e52b85"),
            Part("clip_text.onnx", 42_799_230, "fc8d87978623385c17a46331ffb9cb5ab7fe8b61c513c094602b85f08edd0a0b"),
            Part("clip_image.onnx", 45_543_630, "17d3c037b1d488c10c50e09f6009ea5a198caef4e0e8f4ea5617b7cb2d067ac0"),
        )
    }
}

/**
 * Transforme une image ou une phrase en une liste de nombres ; deux listes proches = le même sujet. Tout se calcule
 * sur le téléphone. [close] rend la mémoire ; ce qui sert se recharge au besoin.
 */
class Vision(private val model: VisionModel) {

    private val env = OrtEnvironment.getEnvironment()
    private var image: OrtSession? = null
    private var text: OrtSession? = null
    private var tokenizer: ClipTokenizer? = null
    /** Fichiers du modèle, lus sur place : à garder tant que les sessions servent. */
    private val mapped = ArrayList<ByteBuffer>()

    private fun open(f: File): OrtSession {
        val b = FileInputStream(f).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, f.length()) }
        mapped += b
        return OrtSession.SessionOptions().use { o ->
            o.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            env.createSession(b, o)
        }
    }

    @Synchronized
    fun image(src: Bitmap): FloatArray {
        val session = image ?: open(model.image).also { image = it }
        // Plus petit côté à 256 puis le centre, comme à l'entraînement ; fond blanc sous une image transparente
        val scale = SIDE.toFloat() / minOf(src.width, src.height)
        val crop = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val px = IntArray(SIDE * SIDE)
        try {
            Canvas(crop).apply { drawColor(Color.WHITE) }.drawBitmap(src, Matrix().apply {
                postScale(scale, scale); postTranslate((SIDE - src.width * scale) / 2f, (SIDE - src.height * scale) / 2f)
            }, Paint(Paint.FILTER_BITMAP_FLAG))
            crop.getPixels(px, 0, SIDE, 0, 0, SIDE, SIDE)
        } finally { crop.recycle() }
        val n = px.size
        val buf = ByteBuffer.allocateDirect(3 * n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until n) {
            val p = px[i]
            buf.put(i, (p shr 16 and 255) / 255f); buf.put(n + i, (p shr 8 and 255) / 255f); buf.put(2 * n + i, (p and 255) / 255f)
        }
        return OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { t -> run(session, "pixel_values", t) }
    }

    /** [english] : voir [FrenchQuery.toEnglish]. */
    @Synchronized
    fun text(english: String): FloatArray {
        val session = text ?: open(model.text).also { text = it }
        val ids = (tokenizer ?: ClipTokenizer.fromJson(model.words.readText()).also { tokenizer = it }).encode(english)
        return OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { t -> run(session, "input_ids", t) }
    }

    private fun run(s: OrtSession, name: String, t: OnnxTensor): FloatArray = s.run(mapOf(name to t)).use { r ->
        @Suppress("UNCHECKED_CAST")
        Look.normalize((r[0].value as Array<FloatArray>)[0])
    }

    @Synchronized
    fun close() {
        image?.close(); text?.close()
        image = null; text = null; tokenizer = null
        mapped.clear()
    }

    private companion object { const val SIDE = 256 }
}

/** Ranger et comparer ce que montrent les photos. Pur Kotlin, testable sans Android. */
object Look {

    fun normalize(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val n = sqrt(s).toFloat().takeIf { it > 0f } ?: 1f
        return FloatArray(v.size) { v[it] / n }
    }

    /** Un octet par nombre : quatre fois moins de place, sans rien changer aux réponses. */
    fun pack(v: FloatArray): ByteArray {
        val top = v.maxOf { abs(it) }.takeIf { it > 0f } ?: 1f
        return ByteArray(v.size) { (v[it] / top * 127).roundToInt().toByte() }
    }

    /** Ressemblance entre une phrase et une photo rangée par [pack] (environ 0,1 : rien à voir ; 0,2 et plus : c'est ça). */
    fun score(text: FloatArray, photo: ByteArray): Float {
        if (photo.size != text.size) return -1f
        var s = 0f; var n = 0
        for (i in text.indices) { val b = photo[i].toInt(); s += text[i] * b; n += b * b }
        return if (n == 0) -1f else s / sqrt(n.toFloat())
    }

    /** Seuils mesurés dans Pellicule (600 photos étiquetées à la main) : à 0,20, 88 % des réponses sont justes. */
    const val SURE = 0.20f
    /** Mot absent du glossaire : peut-être un nom de fichier, on n'affiche que ce qui est net. */
    const val STRICT = 0.23f
    private const val WINDOW = 0.045f
    private const val FLOOR = 0.175f

    /** Les photos qui correspondent, de la plus sûre à la moins sûre ; sujet rare : les plus proches de la meilleure. */
    fun <T> select(scores: List<Pair<T, Float>>, known: Boolean): List<T> {
        val top = scores.maxOfOrNull { it.second } ?: return emptyList()
        val min = if (!known) STRICT else if (top >= FLOOR) minOf(SURE, maxOf(FLOOR, top - WINDOW)) else return emptyList()
        return scores.filter { it.second >= min }.sortedByDescending { it.second }.map { it.first }
    }

    /** « IMG_2031 », « rapport.pdf », « 12/2024 » : un nom de fichier ou une date, pas ce que montre une photo. */
    fun describes(query: String): Boolean {
        val q = query.trim()
        return q.length >= 3 && q.count { it.isLetter() } >= 3 && q.none { it.isDigit() || it in "_./\\@#*" }
    }
}
