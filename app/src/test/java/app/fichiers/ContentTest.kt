package app.fichiers

import app.fichiers.content.DocText
import app.fichiers.content.FrenchQuery
import app.fichiers.content.Gray
import app.fichiers.content.Look
import app.fichiers.content.Markup
import app.fichiers.content.PageImage
import app.fichiers.content.Query
import app.fichiers.content.Scope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** Recherche dans le contenu : ce qui ne dépend pas d'Android. */
class ContentTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, vararg parts: Pair<String, String>) = File(tmp.root, name).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> parts.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }

    private fun office(f: File) = DocText.read(f, DocText.Family.OFFICE)?.let { DocText.tidy(it) }

    // ---------------------------------------------------------------- Requête

    @Test fun requete() {
        assertEquals("\"facture*\" \"edf*\"", Query.match("Facture EDF"))
        assertEquals("\"facture\" \"128 45\"", Query.match("Facture 128,45", whole = true))
        assertEquals("\"énergie*\"", Query.match("l'énergie"))
        assertEquals("\"128 45*\"", Query.match("128,45"))
        assertEquals("\"gh 482 kt*\"", Query.match(" GH-482-KT "))
        assertEquals("\"coeur*\"", Query.match("cœur"))
        // Rien de ce qu'on tape n'est pris pour une commande de l'index
        assertEquals("\"or*\" \"not*\" \"near 2*\"", Query.match("OR NOT \"NEAR/2* -("))
        assertEquals("", Query.match("  *** \"' "))
        assertEquals("\"payer*\"", Query.match("à payer"))
    }

    // ---------------------------------------------------------------- Ce que montrent les photos

    @Test fun photosEnFrancais() {
        assertEquals("a photo of dog on beach", FrenchQuery.toEnglish("chien sur la plage"))
        assertEquals("a photo of red car", FrenchQuery.toEnglish("voiture rouge"))
        listOf("chien", "Voitures", "foret", "coucher de soleil", "rouge", "tableau blanc").forEach { assertTrue(it, FrenchQuery.knows(it)) }
        listOf("dupont", "xyz", "la", "").forEach { assertFalse(it, FrenchQuery.knows(it)) }
    }

    @Test fun nomDeFichierPasUnePhoto() {
        listOf("plage", "chien dans la neige", "île").forEach { assertTrue(it, Look.describes(it)) }
        listOf("IMG_2031", "rapport.pdf", "12/2024", "ch", "facture 128", "a b").forEach { assertFalse(it, Look.describes(it)) }
    }

    @Test fun photosRangeesSansPerte() {
        val r = Random(3)
        repeat(50) {
            // Quelques valeurs très grandes, comme les vraies
            fun v() = Look.normalize(FloatArray(512) { (r.nextGaussian() * if (it % 100 == 0) 8 else 1).toFloat() })
            val a = v(); val b = v()
            val exact = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
            assertEquals(exact, Look.score(a, Look.pack(b)), 0.006f)
        }
        assertEquals(-1f, Look.score(FloatArray(512), ByteArray(3)), 0f)
        assertEquals(-1f, Look.score(FloatArray(4), Look.pack(FloatArray(4))), 0f)
    }

    @Test fun choixDesPhotos() {
        // Sujet courant : tout ce qui dépasse le seuil ; sujet rare : les plus proches de la meilleure ; rien de proche : rien
        assertEquals(listOf(3, 1, 2), Look.select(listOf(1 to .24f, 2 to .205f, 3 to .27f, 4 to .19f), true))
        assertEquals(listOf(1, 2), Look.select(listOf(1 to .195f, 2 to .18f, 3 to .17f), true))
        assertEquals(emptyList<Int>(), Look.select(listOf(1 to .17f), true))
        assertEquals(listOf(3), Look.select(listOf(1 to .22f, 3 to .24f), false))
        assertEquals(emptyList<Int>(), Look.select(emptyList<Pair<Int, Float>>(), true))
    }

    @Test fun extrait() {
        val o = Query.OPEN; val c = Query.CLOSE
        assertEquals(listOf("la " to false, "facture" to true, " d'eau" to false), Query.pieces("la\n${o}facture$c d'eau".replace("\n", " ")))
        assertEquals(emptyList<Pair<String, Boolean>>(), Query.pieces(""))
    }

    // ---------------------------------------------------------------- Ce qui a le droit d'être lu

    @Test fun jamaisLesFichiersCaches() {
        val d = listOf("/s/0/Documents")
        assertTrue(Scope.accepts("/s/0/Documents/a/b.pdf", d))
        assertFalse(Scope.accepts("/s/0/Documents/.a/b.pdf", d))
        assertFalse(Scope.accepts("/s/0/Documents/.b.pdf", d))
        assertFalse(Scope.accepts("/s/0/.Corbeille-Fichiers/x.pdf", listOf("/s/0")))
        assertFalse(Scope.accepts("/s/0/Documents2/b.pdf", d))
        assertFalse(Scope.accepts("/s/0/Documents/film.mp4", d))
    }

    @Test fun parcours() {
        val r = tmp.newFolder("Documents")
        fun f(p: String) = File(r, p).also { it.parentFile!!.mkdirs(); it.writeText("x") }
        f("a.txt"); f("b.jpg"); f(".cache.txt"); f(".secret/c.txt"); f("sous/d.pdf"); f("masque/.nomedia"); f("masque/e.txt"); f("masque/f/g.txt"); f("film.mp4")
        java.nio.file.Files.createSymbolicLink(File(r, "lien").toPath(), r.toPath())
        java.nio.file.Files.createSymbolicLink(File(r, "lien.txt").toPath(), File(r, ".secret/c.txt").toPath())
        // Un dossier choisi deux fois (lui et son parent) n'est lu qu'une fois
        val found = Scope.walk(listOf(r.path, r.path + "/sous")).map { it.path.removePrefix(r.path + "/") }
        assertEquals(setOf("a.txt", "b.jpg", "sous/d.pdf"), found.toSet())
        assertEquals(3, found.size)
        assertEquals("b.jpg", found.last()) // les images après les documents
        assertTrue(Scope.quiet(File(r, "masque/f/g.txt"), listOf(r.path)))
        assertFalse(Scope.quiet(File(r, "sous/d.pdf"), listOf(r.path)))
    }

    // ---------------------------------------------------------------- Textes

    @Test fun codages() {
        assertEquals("façade", DocText.decode("façade".toByteArray()))
        assertEquals("façade", DocText.decode("façade".toByteArray(charset("windows-1252"))))
        assertEquals("façade", DocText.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "façade".toByteArray(Charsets.UTF_16LE)))
        // Coupé au milieu d'un caractère (gros fichier dont on ne lit que le début)
        assertEquals("fa", DocText.decode("faç".toByteArray().copyOf(3)))
        val noise = ByteArray(50_000).also { Random(1).nextBytes(it) }
        assertNull(DocText.decode(noise))
        assertNull(DocText.decode(ByteArray(5000) { (1 + it % 200).toByte() }))
        assertEquals("", DocText.decode(ByteArray(0)))
    }

    @Test fun auPropre() {
        assertEquals("fin du coeur\nnaïve", DocText.tidy("  ﬁn\u00A0 du  c\u00ADœur \r\n\n nai\u0308ve\u0000 "))
        assertEquals(DocText.MAX_CHARS, DocText.tidy("a".repeat(500_000)).length)
    }

    @Test fun html() {
        val t = DocText.tidy(Markup.html("""<html><style>.x{a:b}</style><script>if (a<b && c>d) { x = "</p>'"; }</script><!-- > secret --><P>Mé<b>diat</b>h&egrave;que</P>
            <td title="1 > 0">Lundi</td><td>R&D &amp; 5 < 6 &#233;t&#xE9; &inconnu;fin</td></html>""".reader(), 10_000))
        assertEquals("Médiathèque\nLundi R&D & 5 < 6 été fin", t.lines().joinToString("\n") { it.trim() }.replace("Lundi\nR", "Lundi R"))
        // Balise jamais fermée, texte vide
        assertEquals("a", Markup.html("a<b class='".reader(), 100))
        assertEquals("", Markup.html("".reader(), 100))
    }

    @Test fun documentsWord() {
        val f = zip("a.docx", "word/document.xml" to """<?xml version="1.0"?><w:document><w:p><w:r><w:t>Fac</w:t></w:r><w:r><w:t xml:space="preserve">ture </w:t></w:r><w:del><w:delText>effacé</w:delText></w:del><w:t>EDF</w:t></w:p><w:p><w:t>Total</w:t><w:tab/><w:t>12</w:t></w:p></w:document>""",
            "word/footer1.xml" to "<w:ftr><w:p><w:t>Pied</w:t></w:p></w:ftr>")
        assertEquals("Facture EDF\nTotal 12\nPied", office(f))
        assertEquals("Titre\nun deux", office(zip("a.odt", "content.xml" to "<office:text><text:h>Titre</text:h><text:p>un<text:s/>deux</text:p></office:text>")))
    }

    @Test fun tableur() {
        val f = zip("a.xlsx", "xl/sharedStrings.xml" to "<sst><si><t>Loyer</t></si><si><r><t>Cam</t></r><r><t>ping</t></r></si></sst>",
            "xl/worksheets/sheet1.xml" to """<worksheet><c r="A1" t="s"><v>0</v></c><c r="B1"><f>SUM(A1)</f><v>780.5</v></c><c t="inlineStr"><is><t>note</t></is></c></worksheet>""")
        assertEquals(listOf("Loyer", "Camping", "780.5", "note"), office(f)!!.split(Regex("\\s+")))
    }

    @Test fun fichiersPieges() {
        // 400 Mo de texte dans quelques centaines de Ko
        val bomb = File(tmp.root, "bombe.docx")
        ZipOutputStream(bomb.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml")); val block = "<w:t>".toByteArray() + ByteArray(1 shl 20) { ' '.code.toByte() }
            repeat(400) { z.write(block) }; z.closeEntry()
        }
        val t0 = System.nanoTime()
        assertTrue(DocText.read(bomb, DocText.Family.OFFICE)!!.length <= DocText.MAX_CHARS + 1)
        // Une seule balise sans fin : rien n'est gardé en mémoire
        val endless = File(tmp.root, "balise.docx")
        ZipOutputStream(endless.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml")); z.write("<w".toByteArray()); repeat(200) { z.write(ByteArray(1 shl 20) { 'x'.code.toByte() }) }; z.closeEntry()
        }
        assertEquals("", office(endless))
        assertTrue((System.nanoTime() - t0) / 1e9 < 20)
        // Entités qui se multiplient : jamais développées
        assertEquals("laurier", office(zip("e.docx", "word/document.xml" to "<!DOCTYPE x><w:p><w:t>&b; laurier</w:t></w:p>")))
        assertNull(office(File(tmp.root, "faux.docx").apply { writeBytes(ByteArray(5000) { 7 }) }))
        assertNull(office(File(tmp.root, "vide.docx").apply { createNewFile() }))
        assertNull(office(zip("autre.docx", "truc.xml" to "<a/>")))
    }

    // ---------------------------------------------------------------- Images

    /** Fausse page : des lignes de petits rectangles (lettres), penchée de [deg]. */
    private fun page(deg: Float, dark: Boolean = false): Gray {
        val w = 1000; val h = 1300; val px = ByteArray(w * h) { -26 }
        val r = Random(4)
        var y = 200
        while (y < 1000) {
            var x = 150
            while (x < 850) {
                val lw = 8 + r.nextInt(6)
                if (r.nextInt(6) > 0) for (yy in y until y + 16) for (xx in x until x + lw) if (xx < x + 3 || yy > y + 12) px[yy * w + xx] = 30
                x += lw + 4
            }
            y += 42
        }
        val g = PageImage.rotate(Gray(px, w, h), -deg)
        return if (dark) Gray(ByteArray(g.px.size) { (255 - (g.px[it].toInt() and 255)).toByte() }, g.w, g.h) else g
    }

    @Test fun angleDuTexte() {
        for (deg in listOf(0f, 3f, -8f, 20f, 88f, -75f)) {
            val lines = PageImage.findLines(page(deg))
            assertNotNull("$deg", lines)
            assertEquals(deg, lines!!.angle, 0.7f)
        }
        assertEquals(5f, PageImage.findLines(PageImage.darkOnLight(page(5f, dark = true)))!!.angle, 0.7f)
    }

    @Test fun photoSansTexte() {
        val r = Random(2)
        assertNull(PageImage.findLines(Gray(ByteArray(900 * 700) { -1 }, 900, 700)))
        assertNull(PageImage.findLines(Gray(ByteArray(900 * 700) { r.nextInt(256).toByte() }, 900, 700)))
        // Taches au hasard, comme un feuillage
        val px = ByteArray(900 * 700) { -56 }
        repeat(900) { val x = r.nextInt(880); val y = r.nextInt(680); for (dy in 0..9) for (dx in 0..7) px[(y + dy) * 900 + x + dx] = 40 }
        assertNull(PageImage.findLines(Gray(px, 900, 700)))
        // Tailles extrêmes
        assertNull(PageImage.findLines(Gray(ByteArray(3), 3, 1)))
        assertNull(PageImage.findLines(Gray(ByteArray(9000), 1, 9000)))
    }

    @Test fun redresser() {
        val g = Gray(byteArrayOf(1, 2, 3, 4, 5, 6), 3, 2)
        assertEquals(listOf<Byte>(6, 5, 4, 3, 2, 1), PageImage.turned(g).px.toList())
        val r = PageImage.rotate(g, 90f)
        assertEquals(2 to 3, r.w to r.h)
        assertEquals(setOf<Byte>(1, 2, 3, 4, 5, 6), r.px.toSet())
        assertTrue(abs(PageImage.level(Gray(ByteArray(400) { 100 }, 20, 20)).px[210].toInt() and 255) >= 249)
    }
}
