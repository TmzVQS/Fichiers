package app.fichiers.content

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresExtension
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/**
 * Lit le texte d'un fichier, entièrement sur le téléphone. N'est utilisé que dans le processus à part de
 * [ReaderService] : les lecteurs de PDF et d'images d'Android et Tesseract sont du code natif, qu'un fichier
 * abîmé peut faire tomber. Ouvre les fichiers en lecture seule, n'écrit rien, ne note rien dans les journaux.
 */
class Reader(private val context: Context) {

    private var api: TessBaseAPI? = null
    private var ocrMissing = false
    private var deadline = 0L
    private val late get() = SystemClock.elapsedRealtime() > deadline

    /** Texte de [file] (vide s'il n'y en a pas), ou null s'il est illisible (abîmé, chiffré, trop gros). */
    fun read(file: File): String? {
        val family = DocText.family(file.name) ?: return null
        if (file.length() !in 1..DocText.maxSize(family)) return null
        deadline = SystemClock.elapsedRealtime() + SOFT_LIMIT_MS
        val text = when (family) {
            DocText.Family.PDF -> pdf(file)
            DocText.Family.IMAGE -> image(file)
            else -> DocText.read(file, family)
        }
        return text?.let { DocText.tidy(it) }
    }

    // ------------------------------------------------------------------ PDF

    /** Une page de PDF, quelle que soit la version d'Android : son texte (null si Android ne sait pas le donner), son image. */
    private class Page(val width: Int, val height: Int, val text: String?, val render: (Bitmap, Matrix) -> Unit)

    private fun pdf(file: File): String? {
        val out = StringBuilder()
        var scanned = 0
        // Le texte d'abord ; une page sans texte est un scan, lu comme une photo
        fun page(p: Page) {
            val text = p.text.orEmpty()
            if (text.count { it.isLetterOrDigit() } >= MIN_PAGE_LETTERS || scanned >= MAX_SCANNED) { out.append(text).append('\n'); return }
            scanned++
            val k = sqrt(PIXELS / (p.width.coerceAtLeast(1).toDouble() * p.height.coerceAtLeast(1))).toFloat()
            val w = (p.width * k).toInt().coerceIn(1, MAX_SIDE); val h = (p.height * k).toInt().coerceIn(1, MAX_SIDE)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val g = try {
                bmp.eraseColor(Color.WHITE)
                p.render(bmp, Matrix().apply { setScale(k, k) })
                gray(bmp)
            } finally { bmp.recycle() }
            out.append(text).append('\n').append(ocr(g)).append('\n')
        }
        fun more(i: Int) = i < MAX_PAGES && out.length < DocText.MAX_CHARS && !late
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            if (Build.VERSION.SDK_INT >= 35) PdfRenderer(fd).use { r ->
                var i = 0
                while (i < r.pageCount && more(i)) {
                    r.openPage(i).use { p -> page(Page(p.width, p.height, p.textContents.joinToString("\n") { it.text }) { b, m -> p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }) }
                    i++
                }
            } else if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13) recent(fd, ::page, ::more)
            else PdfRenderer(fd).use { r ->
                // Android plus ancien : il ne donne pas le texte d'un PDF, chaque page est lue comme un scan
                var i = 0
                while (i < r.pageCount && scanned < MAX_SCANNED && more(i)) {
                    r.openPage(i).use { p -> page(Page(p.width, p.height, null) { b, m -> p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }) }
                    i++
                }
            }
        } catch (_: IOException) { if (out.isBlank()) return null }
        catch (_: SecurityException) { return null } // protégé par un mot de passe
        catch (_: IllegalStateException) { if (out.isBlank()) return null }
        catch (_: IllegalArgumentException) { if (out.isBlank()) return null }
        finally { runCatching { fd.close() } }
        return out.toString()
    }

    /** Android 12 à 14 à jour : le lecteur de PDF récent est fourni par un module du système. */
    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
    private fun recent(fd: ParcelFileDescriptor, page: (Page) -> Unit, more: (Int) -> Boolean) = PdfRendererPreV(fd).use { r ->
        var i = 0
        while (i < r.pageCount && more(i)) {
            r.openPage(i).use { p ->
                page(Page(p.width, p.height, p.textContents.joinToString("\n") { it.text }) { b, m ->
                    p.render(b, null, m, android.graphics.pdf.RenderParams.Builder(android.graphics.pdf.RenderParams.RENDER_MODE_FOR_PRINT).build())
                })
            }
            i++
        }
    }

    // ------------------------------------------------------------------ Ce que montre une photo

    private val vision by lazy { Vision(VisionModel(context)) }

    /** Ce que montre l'image ([Look.pack]), ou null si elle est illisible ou minuscule. */
    fun look(file: File): ByteArray? {
        if (DocText.family(file.name) != DocText.Family.IMAGE || file.length() !in 1..DocText.maxSize(DocText.Family.IMAGE)) return null
        val bmp = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, info, _ ->
                val w = info.size.width; val h = info.size.height
                if (w.toLong() * h > MAX_IMAGE_PIXELS || minOf(w, h) < 64) throw TooBig()
                // Une petite image suffit : décodage bien plus rapide
                val k = (320.0 / minOf(w, h)).coerceAtMost(1.0).coerceAtMost(4096.0 / maxOf(w, h))
                d.setTargetSize((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setOnPartialImageListener { true }
            }
        } catch (_: IOException) { return null } catch (_: TooBig) { return null } catch (_: IllegalArgumentException) { return null }
        return try { Look.pack(vision.image(bmp)) } finally { bmp.recycle() }
    }

    // ------------------------------------------------------------------ Images

    private class TooBig : RuntimeException()

    private fun image(file: File): String? {
        var tiny = false
        val bmp = try {
            // Décodée directement à la bonne taille (une photo de 200 millions de points ne passe jamais en entier), et à l'endroit
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, info, _ ->
                val w = info.size.width; val h = info.size.height
                if (w.toLong() * h > MAX_IMAGE_PIXELS) throw TooBig()
                tiny = minOf(w, h) < 100 || maxOf(w, h) < 240
                val long = maxOf(w, h) > 3 * minOf(w, h) // capture d'écran défilante, ticket
                var k = sqrt((if (long) 2 else 1) * PIXELS / (w.toDouble() * h)).coerceAtMost(if (maxOf(w, h) < 1300) 2.0 else 1.0)
                k = minOf(k, MAX_SIDE.toDouble() / maxOf(w, h))
                d.setTargetSize((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setOnPartialImageListener { true } // photo coupée : on lit ce qu'il en reste
            }
        } catch (_: IOException) { return null } catch (_: TooBig) { return null } catch (_: IllegalArgumentException) { return null }
        val g = try { if (tiny) return "" else gray(bmp) } finally { bmp.recycle() }
        return ocr(g)
    }

    private fun gray(b: Bitmap): Gray {
        val w = b.width; val h = b.height
        val g = ByteArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                // Fond transparent d'un PNG : comme du papier blanc
                val a = p ushr 24
                val v = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 151 + (p and 255) * 28) shr 8
                g[y * w + x] = (if (a == 255) v else (v * a + 255 * (255 - a)) / 255).toByte()
            }
        }
        return Gray(g, w, h)
    }

    // ------------------------------------------------------------------ Reconnaissance de caractères

    /** Texte lu sur une image, redressée au besoin ; vide si elle n'a pas l'air d'en contenir. */
    private fun ocr(image: Gray): String {
        val g = PageImage.darkOnLight(image)
        val lines = PageImage.findLines(g) ?: return ""
        val api = engine() ?: return ""
        val straight = PageImage.level(PageImage.rotate(g, lines.angle))
        val first = recognize(api, straight)
        if (first.sure || late) return first.kept
        // Illisible dans ce sens : peut-être tête en bas
        val second = recognize(api, PageImage.turned(straight))
        return listOf(first, second).maxBy { it.letters }.kept
    }

    private class Words(val text: String, val letters: Int, median: Float) {
        val sure = median >= 70 && letters >= 12
        /** Une photo sans texte donne quelques mots au hasard, peu sûrs : on n'en garde rien. */
        val kept = if (median >= 45 && letters >= 8) text else ""
    }

    private fun recognize(api: TessBaseAPI, g: Gray): Words {
        api.setImage(g.px, g.w, g.h, 1, g.w)
        api.utF8Text // lance la lecture ; le résultat est repris mot à mot, avec sa confiance
        val out = StringBuilder()
        var letters = 0
        val marks = ArrayList<Float>()
        val it = api.resultIterator ?: return Words("", 0, 0f)
        try {
            it.begin()
            val word = TessBaseAPI.PageIteratorLevel.RIL_WORD
            do {
                val t = it.getUTF8Text(word)?.trim().orEmpty()
                if (t.none { c -> c.isLetterOrDigit() }) continue
                val c = it.confidence(word)
                marks += c
                if (c < 55) continue
                letters += t.count { x -> x.isLetterOrDigit() }
                out.append(t).append(if (it.isAtFinalElement(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE, word)) '\n' else ' ')
            } while (it.next(word))
        } finally { it.delete(); api.clear() }
        return Words(out.toString(), letters, if (marks.isEmpty()) 0f else marks.sorted()[marks.size / 2])
    }

    /** Tesseract, prêt au premier besoin ; null s'il n'existe pas pour ce processeur (les autres documents sont lus quand même). */
    private fun engine(): TessBaseAPI? {
        api?.let { return it }
        if (ocrMissing) return null
        return try {
            val a = TessBaseAPI()
            if (!a.init(data().path, "fra", TessBaseAPI.OEM_LSTM_ONLY)) throw IOException("Tesseract")
            a.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            a.also { api = it }
        } catch (_: Throwable) { ocrMissing = true; null }
    }

    /** Tesseract veut ses données dans un vrai dossier : copiées une fois, hors des sauvegardes. */
    private fun data(): File {
        val dir = File(context.noBackupFilesDir, "ocr")
        val file = File(dir, "tessdata/fra.traineddata")
        val size = context.assets.open("tessdata/fra.traineddata").use { it.available().toLong() }
        if (file.length() != size) {
            file.parentFile!!.mkdirs()
            val tmp = File(file.parentFile, "fra.tmp")
            context.assets.open("tessdata/fra.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(file)
        }
        return dir
    }

    companion object {
        /** Passé ce délai, on garde ce qui est déjà lu (long PDF scanné). Le processus est arrêté de force bien après. */
        const val SOFT_LIMIT_MS = 45_000L
        private const val MAX_PAGES = 300
        /** Pages scannées lues par PDF : les premières suffisent presque toujours à le retrouver. */
        private const val MAX_SCANNED = 12
        private const val MIN_PAGE_LETTERS = 20
        /** Points d'une page à lire : lettres d'une vingtaine de points de haut sur une feuille A4. */
        private const val PIXELS = 5_070_000.0
        private const val MAX_SIDE = 12_000
        private const val MAX_IMAGE_PIXELS = 300_000_000L
    }
}
