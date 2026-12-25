package app.fichiers

import app.fichiers.data.Archives
import app.fichiers.data.BatchRename
import app.fichiers.data.ConflictChoice
import app.fichiers.data.Duplicates
import app.fichiers.data.EmptyFolders
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import app.fichiers.data.Kinds
import app.fichiers.data.PasswordNeededException
import app.fichiers.data.RenameRule
import app.fichiers.data.Sort
import app.fichiers.data.SortBy
import app.fichiers.data.Transfer
import app.fichiers.data.Trash
import app.fichiers.vault.VaultCorruptException
import app.fichiers.vault.VaultCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.random.Random

class CoreTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File

    @Before fun setUp() { root = tmp.newFolder("racine") }

    private fun file(path: String, content: String = path): File =
        File(root, path).apply { parentFile.mkdirs(); writeText(content) }

    private fun dir(path: String) = File(root, path).apply { mkdirs() }

    // ---------------------------------------------------------------- Noms et tri

    @Test fun naturalSortAndFoldersFirst() {
        val names = listOf("photo 10.jpg", "Photo 2.jpg", "été.txt", "Album", "zèbre", "abc")
        names.forEach { if (it == "Album") dir(it) else file(it) }
        val sorted = Fs.sort(Fs.list(root, false), Sort(SortBy.NAME)).map { it.name }
        assertEquals(listOf("Album", "abc", "été.txt", "Photo 2.jpg", "photo 10.jpg", "zèbre"), sorted)
        val desc = Fs.sort(Fs.list(root, false), Sort(SortBy.NAME, descending = true)).map { it.name }
        assertEquals("Album", desc.first())
        assertEquals("abc", desc.last())
        file("photo.jpg"); file("photo (1).jpg")
        val p = Fs.sort(Fs.list(root, false), Sort(SortBy.NAME)).map { it.name }.filter { it.startsWith("photo") || it.startsWith("Photo") }
        assertTrue(p.indexOf("photo.jpg") < p.indexOf("photo (1).jpg"))
    }

    @Test fun hiddenAndTrashAreFiltered() {
        file(".cache"); file("visible"); dir(Fs.TRASH_DIR)
        assertEquals(listOf("visible"), Fs.list(root, false).map { it.name })
        assertEquals(setOf(".cache", "visible"), Fs.list(root, true).map { it.name }.toSet())
    }

    @Test fun uniqueNames() {
        file("a.txt"); file("a (1).txt"); file("b.tar.gz"); dir("Dossier")
        assertEquals("a (2).txt", Fs.uniqueTarget(root, "a.txt", false).name)
        assertEquals("a (2).txt", Fs.uniqueTarget(root, "a (1).txt", false).name)
        assertEquals("b (1).tar.gz", Fs.uniqueTarget(root, "b.tar.gz", false).name)
        assertEquals("Dossier (1)", Fs.uniqueTarget(root, "Dossier", true).name)
        assertEquals("libre.txt", Fs.uniqueTarget(root, "libre.txt", false).name)
        assertEquals(".bashrc" to "", Fs.splitName(".bashrc", false))
    }

    @Test fun nameValidation() {
        assertNull(Fs.nameError("Vacances 2026 (été).jpg"))
        assertNull(Fs.nameError("unité 007"))
        assertNotNull(Fs.nameError(""))
        assertNotNull(Fs.nameError("a/b"))
        assertNotNull(Fs.nameError(".."))
        assertNotNull(Fs.nameError("x".repeat(300)))
    }

    @Test fun kinds() {
        assertEquals(Kind.IMAGE, Kinds.kindOf("IMG_001.JPG"))
        assertEquals(Kind.ARCHIVE, Kinds.kindOf("a.7z"))
        assertTrue(Kinds.isArchive("site.tar.gz"))
        assertTrue(Kinds.isText("notes.md"))
        assertEquals("application/pdf", Kinds.mime("doc.PDF"))
        assertEquals("application/octet-stream", Kinds.mime("inconnu.xyz"))
        assertEquals("", Kinds.extension(".bashrc"))
        assertEquals(Kind.FOLDER, Kinds.kind(root))
    }

    @Test fun formatSize() {
        assertEquals("999 o", Fs.formatSize(999))
        assertEquals("1,5 Ko", Fs.formatSize(1500))
        assertEquals("250 Mo", Fs.formatSize(250_000_000))
    }

    // ---------------------------------------------------------------- Copier, déplacer

    private fun transfer(choice: ConflictChoice = ConflictChoice.KEEP_BOTH, asked: MutableList<String>? = null) =
        Transfer(onConflict = { c -> asked?.add(c.target.name); choice to false })

    @Test fun copyFolderRecursively() = runBlocking {
        file("src/a.txt", "A"); file("src/sous/b.txt", "B"); dir("src/vide")
        val dest = dir("dest")
        val r = transfer().run(listOf(File(root, "src")), dest, move = false)
        assertTrue(r.errors.isEmpty())
        assertEquals("B", File(dest, "src/sous/b.txt").readText())
        assertTrue(File(dest, "src/vide").isDirectory)
        assertTrue(File(root, "src/a.txt").exists()) // l'original reste
    }

    @Test fun copyIntoSameFolderMakesCopyWithoutAsking() = runBlocking {
        val f = file("note.txt", "x")
        val asked = mutableListOf<String>()
        transfer(asked = asked).run(listOf(f), root, move = false)
        assertTrue(asked.isEmpty())
        assertEquals("x", File(root, "note (1).txt").readText())
    }

    @Test fun refuseCopyIntoItself() = runBlocking {
        file("d/x.txt"); val inner = dir("d/inner")
        val r = transfer().run(listOf(File(root, "d")), inner, move = false)
        assertEquals(1, r.errors.size)
        assertFalse(File(inner, "d").exists())
    }

    @Test fun moveRenamesAndRemovesSource() = runBlocking {
        file("m/a.txt", "A"); val dest = dir("dest")
        val r = transfer().run(listOf(File(root, "m")), dest, move = true)
        assertTrue(r.errors.isEmpty())
        assertFalse(File(root, "m").exists())
        assertEquals("A", File(dest, "m/a.txt").readText())
    }

    @Test fun moveIntoSameFolderIsNoOp() = runBlocking {
        val f = file("same.txt", "s")
        val r = transfer().run(listOf(f), root, move = true)
        assertEquals(1, r.skipped)
        assertTrue(f.exists())
    }

    @Test fun conflictChoices() = runBlocking {
        val dest = dir("dest")
        File(dest, "x.txt").writeText("ancien")
        val src = file("x.txt", "nouveau")
        transfer(ConflictChoice.SKIP).run(listOf(src), dest, false)
        assertEquals("ancien", File(dest, "x.txt").readText())
        transfer(ConflictChoice.REPLACE).run(listOf(src), dest, false)
        assertEquals("nouveau", File(dest, "x.txt").readText())
        assertFalse(File(dest, ".x.txt.partiel").exists())
        transfer(ConflictChoice.KEEP_BOTH).run(listOf(src), dest, false)
        assertEquals("nouveau", File(dest, "x (1).txt").readText())
    }

    @Test fun replaceWithMoveKeepsNothingBehind() = runBlocking {
        val dest = dir("dest")
        File(dest, "y.txt").writeText("ancien")
        val src = file("y.txt", "nouveau")
        transfer(ConflictChoice.REPLACE).run(listOf(src), dest, true)
        assertEquals("nouveau", File(dest, "y.txt").readText())
        assertFalse(src.exists())
        assertEquals(listOf("y.txt"), dest.list()!!.toList())
    }

    @Test fun mergeFolders() = runBlocking {
        file("a/1.txt", "un"); file("a/sub/2.txt", "deux")
        file("dest/a/0.txt", "zero"); file("dest/a/sub/2.txt", "ancien")
        val asked = mutableListOf<String>()
        val t = Transfer(onConflict = { c ->
            asked += c.target.name
            (if (c.bothFolders) ConflictChoice.MERGE else ConflictChoice.REPLACE) to false
        })
        t.run(listOf(File(root, "a")), File(root, "dest"), move = true)
        assertEquals("zero", File(root, "dest/a/0.txt").readText())
        assertEquals("un", File(root, "dest/a/1.txt").readText())
        assertEquals("deux", File(root, "dest/a/sub/2.txt").readText())
        assertFalse(File(root, "a").exists())
        assertEquals(listOf("a", "sub", "2.txt"), asked)
    }

    @Test fun applyToAllAsksOnce() = runBlocking {
        val dest = dir("dest")
        val srcs = (1..3).map { file("f$it.txt", "n$it").also { s -> File(dest, s.name).writeText("old") } }
        var asks = 0
        Transfer(onConflict = { asks++; ConflictChoice.REPLACE to true }).run(srcs, dest, false)
        assertEquals(1, asks)
        assertEquals("n3", File(dest, "f3.txt").readText())
    }

    @Test fun cancelDeletesPartialCopy() {
        val big = File(root, "gros.bin").apply { writeBytes(Random.nextBytes(3_000_000)) }
        val dest = dir("dest")
        var calls = 0
        try {
            Fs.copyFile(big, File(dest, "gros.bin"), { }, { ++calls > 3 })
            fail("aurait dû être annulé")
        } catch (e: Fs.CancelledException) { }
        assertFalse(File(dest, "gros.bin").exists())
    }

    @Test fun cancelledTransferThrowsCancellation() = runBlocking {
        val big = File(root, "gros.bin").apply { writeBytes(Random.nextBytes(2_000_000)) }
        val job = kotlinx.coroutines.Job()
        val t = Transfer(onConflict = { ConflictChoice.SKIP to false }, onProgress = { if (it.doneBytes > 0) job.cancel() })
        try {
            kotlinx.coroutines.withContext(job) { t.run(listOf(big), dir("dest"), false) }
            fail("annulation attendue")
        } catch (e: CancellationException) { }
        assertFalse(File(root, "dest/gros.bin").exists())
    }

    @Test fun sizeAndCount() {
        file("s/a.txt", "12345"); file("s/b/c.txt", "123")
        assertEquals(8, Fs.size(File(root, "s")))
        assertEquals(2 to 1, Fs.count(File(root, "s")))
        assertTrue(Fs.isInside(File(root, "s/b"), File(root, "s")))
        assertFalse(Fs.isInside(File(root, "s2"), File(root, "s")))
    }

    // ---------------------------------------------------------------- Corbeille

    @Test fun trashPutRestorePurge() {
        val trash = Trash(root)
        val f = file("Documents/rapport.pdf", "pdf")
        val d = file("Photos/vac/1.jpg", "jpg").parentFile!!
        val i1 = trash.put(f, now = 1000)
        val i2 = trash.put(d, now = 2000)
        assertFalse(f.exists())
        assertEquals(listOf("vac", "rapport.pdf"), trash.items().map { it.name })
        assertTrue(File(trash.dir, ".nomedia").exists())
        // La place d'origine est reprise : on restaure sous un autre nom
        file("Documents/rapport.pdf", "nouveau")
        val back = trash.restore(i1)
        assertEquals("rapport (1).pdf", back.name)
        assertEquals("pdf", back.readText())
        // Dossier d'origine supprimé entre-temps : il est recréé
        File(root, "Photos").deleteRecursively()
        assertEquals("jpg", File(trash.restore(i2), "1.jpg").readText())
        // Purge des anciens
        trash.put(file("vieux.txt"), now = 0)
        trash.put(file("recent.txt"), now = Trash.KEEP_MS)
        assertEquals(1, trash.purge(Trash.KEEP_MS, now = Trash.KEEP_MS + 10))
        assertEquals(listOf("recent.txt"), trash.items().map { it.name })
        trash.empty()
        assertTrue(trash.items().isEmpty())
    }

    // ---------------------------------------------------------------- Archives

    @Test fun zipRoundTripWithUnicodeAndFolders() {
        file("z/été/photo.txt", "contenu")
        dir("z/vide")
        val zip = File(root, "archive.zip")
        Archives.compress(listOf(File(root, "z")), zip)
        val names = Archives.list(zip).map { it.path }.toSet()
        assertTrue("z/été/photo.txt" in names)
        assertTrue("z/vide/" in names)
        val out = dir("out")
        Archives.extract(zip, out)
        assertEquals("contenu", File(out, "z/été/photo.txt").readText())
        assertTrue(File(out, "z/vide").isDirectory)
        assertEquals("archive", Archives.baseName(zip))
    }

    @Test fun extractOnlySelection() {
        file("s/a.txt", "a"); file("s/b/c.txt", "c")
        val zip = File(root, "sel.zip")
        Archives.compress(listOf(File(root, "s")), zip)
        val out = dir("out")
        Archives.extract(zip, out, only = setOf("s/b"))
        assertTrue(File(out, "s/b/c.txt").exists())
        assertFalse(File(out, "s/a.txt").exists())
    }

    @Test fun zipSlipIsBlocked() {
        val zip = File(root, "piege.zip")
        ZipArchiveOutputStream(zip).use { z ->
            z.putArchiveEntry(ZipArchiveEntry("../../evade.txt")); z.write("x".toByteArray()); z.closeArchiveEntry()
        }
        val out = dir("out")
        try { Archives.extract(zip, out); fail("chemin interdit accepté") } catch (e: IOException) { }
        assertFalse(File(root, "evade.txt").exists())
        assertFalse(File(root.parentFile, "evade.txt").exists())
    }

    @Test fun tarGzAnd7z() {
        val tgz = File(root, "site.tar.gz")
        TarArchiveOutputStream(GzipCompressorOutputStream(tgz.outputStream())).use { t ->
            val data = "page".toByteArray()
            t.putArchiveEntry(TarArchiveEntry("site/index.html").apply { size = data.size.toLong() })
            t.write(data); t.closeArchiveEntry()
        }
        assertEquals(listOf("site/index.html"), Archives.list(tgz).map { it.path })
        val out = dir("out")
        Archives.extract(tgz, out)
        assertEquals("page", File(out, "site/index.html").readText())
        assertEquals("site", Archives.baseName(tgz))

        val sz = File(root, "a.7z")
        SevenZOutputFile(sz).use { z ->
            val e = SevenZArchiveEntry().apply { name = "dans7z/n.txt"; size = 4 }
            z.putArchiveEntry(e); z.write("sept".toByteArray()); z.closeArchiveEntry()
        }
        Archives.extract(sz, dir("out7"))
        assertEquals("sept", File(root, "out7/dans7z/n.txt").readText())
    }

    @Test fun unsupportedAndBrokenArchives() {
        val broken = file("casse.zip", "pas un zip")
        try { Archives.list(broken); fail() } catch (e: IOException) { }
        assertFalse(Archives.supported(file("x.txt")))
    }

    // ---------------------------------------------------------------- Coffre (chiffrement)

    @Test fun cryptoRoundTripAllSizes() {
        val key = VaultCrypto.newKey()
        for (size in listOf(0, 1, VaultCrypto.CHUNK - 1, VaultCrypto.CHUNK, VaultCrypto.CHUNK + 1, 3 * VaultCrypto.CHUNK, 200_000)) {
            val data = Random.nextBytes(size)
            val enc = VaultCrypto.encryptBytes(data, key)
            assertArrayEquals("taille $size", data, VaultCrypto.decryptBytes(enc, key))
        }
    }

    @Test fun cryptoDetectsTamperingTruncationAndWrongKey() {
        val key = VaultCrypto.newKey()
        val data = Random.nextBytes(3 * VaultCrypto.CHUNK + 10)
        val enc = VaultCrypto.encryptBytes(data, key)
        fun bad(bytes: ByteArray, k: ByteArray = key) {
            try { VaultCrypto.decrypt(bytes.inputStream(), ByteArrayOutputStream(), k); fail("accepté à tort") } catch (e: VaultCorruptException) { }
        }
        bad(enc.copyOf().also { it[100] = (it[100] + 1).toByte() })            // un octet modifié
        bad(enc.copyOf(13 + 2 * (VaultCrypto.CHUNK + 16)))                    // coupé pile entre deux blocs
        bad(enc.copyOf(enc.size - 1))                                          // dernier octet manquant
        bad(enc, VaultCrypto.newKey())                                         // mauvaise clé
        bad("bonjour".toByteArray())                                           // pas un fichier du coffre
    }

    @Test fun keyWrappingWithPin() {
        val master = VaultCrypto.newKey()
        val salt = VaultCrypto.newSalt()
        val kek = VaultCrypto.deriveKey("1234".toCharArray(), salt, iterations = 1000)
        val wrapped = VaultCrypto.seal(master, kek)
        assertArrayEquals(master, VaultCrypto.open(wrapped, VaultCrypto.deriveKey("1234".toCharArray(), salt, 1000)))
        try { VaultCrypto.open(wrapped, VaultCrypto.deriveKey("1235".toCharArray(), salt, 1000)); fail() } catch (e: VaultCorruptException) { }
    }

    // ---------------------------------------------------------------- Outils

    @Test fun duplicates() {
        val big = Random.nextBytes(100_000)
        val a = File(root, "a.bin").apply { writeBytes(big) }
        val b = File(dir("copie"), "a.bin").apply { writeBytes(big) }
        val c = File(root, "c.bin").apply { writeBytes(big.copyOf().also { it[50_000] = (it[50_000] + 1).toByte() }) } // même taille, milieu différent
        file("petit1.txt", "pareil"); file("petit2.txt", "pareil"); file("autre.txt", "différent")
        val groups = Duplicates.find(listOf(a, b, c, File(root, "petit1.txt"), File(root, "petit2.txt"), File(root, "autre.txt")))
        assertEquals(2, groups.size)
        assertEquals(setOf(a.canonicalPath, b.canonicalPath), groups[0].map { it.canonicalPath }.toSet())
        assertEquals(setOf("petit1.txt", "petit2.txt"), groups[1].map { it.name }.toSet())
    }

    @Test fun emptyFolders() {
        dir("vide1"); dir("vide2/sous/sous"); file("plein/a.txt"); dir("plein/vidededans"); dir("Android/data")
        val found = EmptyFolders.find(root).map { it.relativeTo(root).path }
        assertEquals(listOf("plein/vidededans", "vide1", "vide2"), found)
    }

    @Test fun batchRename() {
        val files = listOf(file("IMG_1.jpg"), file("IMG_2.jpg"), file("IMG_3.jpg"))
        val preview = BatchRename.preview(files, RenameRule.Numbered("Vacances", start = 1, digits = 2))
        assertEquals(listOf("Vacances 01.jpg", "Vacances 02.jpg", "Vacances 03.jpg"), preview.map { it.second })
        assertTrue(preview.all { it.third == null })
        BatchRename.apply(files, RenameRule.Numbered("Vacances"))
        assertTrue(File(root, "Vacances 03.jpg").exists())
        // Échange de noms : possible grâce aux noms provisoires
        val x = file("x.txt", "X"); val y = file("y.txt", "Y")
        BatchRename.apply(listOf(x, y), RenameRule.Replace("x", "tmp"))
        assertEquals("X", File(root, "tmp.txt").readText())
        // Conflit avec un fichier existant non concerné : refusé, rien ne bouge
        file("Doc 01.txt", "existant"); val z = file("z.txt", "Z")
        assertNotNull(BatchRename.preview(listOf(z), RenameRule.Numbered("Doc")).single().third)
        try { BatchRename.apply(listOf(z), RenameRule.Numbered("Doc")); fail() } catch (e: IOException) { }
        assertTrue(z.exists())
        assertEquals("ABC.txt", BatchRename.newName(File("abc.txt"), RenameRule.Case(upper = true), 0))
        assertEquals("pre-abc-suf.txt", BatchRename.newName(File("abc.txt"), RenameRule.Affix("pre-", "-suf"), 0))
    }

    /** Le stockage d'Android ne distingue pas majuscules et minuscules : deux noms qui n'en diffèrent que par là s'écraseraient. */
    @Test fun batchRenameNeverOverwrites() {
        val a = file("r/Plage1.txt", "A"); val b = file("r/plage11.txt", "B")
        val rule = RenameRule.Replace("1", "")
        assertTrue(BatchRename.preview(listOf(a, b), rule).all { it.third != null })
        try { BatchRename.apply(listOf(a, b), rule); fail() } catch (e: IOException) { }
        assertEquals(listOf("A", "B"), listOf(a.readText(), b.readText()))
        // Changer seulement la casse reste permis
        assertNull(BatchRename.preview(listOf(a), RenameRule.Case(upper = true)).single().third)
        assertEquals("A", BatchRename.apply(listOf(a), RenameRule.Case(upper = true)).single().readText())
        assertTrue("PLAGE1.txt" in File(root, "r").list()!!)
    }

    /** « Remplacer pour les suivants » ne doit jamais effacer un dossier entier sans le demander. */
    @Test fun replaceForAllStillAsksBeforeErasingFolder() = runBlocking {
        val f = file("s/a.txt", "a"); val g = file("s/b", "b")
        file("d/a.txt", "ancien"); file("d/b/important.txt", "à garder")
        val asked = mutableListOf<Boolean>()
        val r = Transfer(onConflict = { c -> asked += c.mixed; (if (c.mixed) ConflictChoice.SKIP else ConflictChoice.REPLACE) to true })
            .run(listOf(f, g), File(root, "d"), move = true)
        assertEquals(listOf(false, true), asked)
        assertEquals("à garder", File(root, "d/b/important.txt").readText())
        assertEquals("a", File(root, "d/a.txt").readText())
        assertTrue(g.exists())
        assertEquals(1, r.skippedTop)
        assertEquals(listOf(f to File(root, "d/a.txt")), r.moved)
    }

    /** Un sous-élément ignoré dans une fusion : le dossier compte quand même comme déplacé. */
    @Test fun mergeCountsTopLevelOnly() = runBlocking {
        file("a/1.txt", "un"); file("a/2.txt", "neuf"); file("dest/a/2.txt", "ancien")
        val r = Transfer(onConflict = { c -> (if (c.bothFolders) ConflictChoice.MERGE else ConflictChoice.SKIP) to false })
            .run(listOf(File(root, "a")), File(root, "dest"), move = true)
        assertEquals(1, r.skipped); assertEquals(0, r.skippedTop)
        assertEquals("neuf", File(root, "a/2.txt").readText())
        assertEquals("ancien", File(root, "dest/a/2.txt").readText())
        assertTrue(r.moved.isEmpty())
    }

    @Test fun sevenZWithPassword() {
        val sz = File(System.getenv("DEMO_7Z") ?: File(root, "p.7z").path)
        SevenZOutputFile(sz, "test-4821".toCharArray()).use { z ->
            z.putArchiveEntry(SevenZArchiveEntry().apply { name = "Secret/demo.txt"; size = 7 }); z.write("inventé".toByteArray(Charsets.ISO_8859_1)); z.closeArchiveEntry()
        }
        fun out(pwd: String?) = Archives.extract(sz, File(root, "sortie"), pwd)
        try { out(null); fail() } catch (e: PasswordNeededException) { assertFalse(e.wrong) }
        try { out("faux"); fail() } catch (e: PasswordNeededException) { assertTrue(e.wrong) }
        assertEquals("inventé", out("test-4821").single().readText(Charsets.ISO_8859_1))
    }

    @Test fun passwordExceptionMessages() {
        assertEquals("Mot de passe incorrect", PasswordNeededException(true).message)
    }

    /** « X/X » (fichier X dans un dossier X) remonté d'un cran avec « Remplacer » : le dossier contient le fichier, rien n'est effacé. */
    @Test fun replacingTheFolderThatContainsTheFileIsRefused() = runBlocking {
        val f = file("photo/photo", "précieux"); file("photo/autre.txt", "aussi")
        val r = transfer(ConflictChoice.REPLACE).run(listOf(f), root, move = true)
        assertEquals(1, r.errors.size)
        assertEquals("précieux", f.readText())
        assertEquals("aussi", File(root, "photo/autre.txt").readText())
    }

    @Test fun replacingAFolderByAFileLeavesNothingBehind() = runBlocking {
        val f = file("a/nom", "nouveau"); file("b/nom/vieux.txt", "vieux")
        val r = transfer(ConflictChoice.REPLACE).run(listOf(f), File(root, "b"), move = true)
        assertTrue(r.errors.isEmpty())
        assertEquals("nouveau", File(root, "b/nom").readText())
        assertEquals(listOf("nom"), File(root, "b").list()!!.toList())
    }

    @Test fun emptyFolderIsCheckedAgain() {
        val d = dir("vide"); dir("vide/sous")
        assertTrue(app.fichiers.data.EmptyFolders.isEmpty(d))
        file("vide/sous/arrivé.txt", "x")
        assertTrue(!app.fichiers.data.EmptyFolders.isEmpty(d))
    }

    @Test fun duplicatesSeeAFileThatChanged() {
        val a = file("a.bin", "x".repeat(50_000)); val b = file("b.bin", "x".repeat(50_000))
        assertEquals(1, Duplicates.find(listOf(a, b)).size)
        b.writeText("y".repeat(50_000)); b.setLastModified(a.lastModified() + 5_000)
        assertEquals(0, Duplicates.find(listOf(a, b)).size)
    }

    @org.junit.Test fun changelogSinceInstalled() {
        val json = org.json.JSONArray("""[
            {"tag_name":"v2.0.7","body":"- Moins de place"},
            {"tag_name":"v2.1.0-beta","body":"essai","prerelease":true},
            {"tag_name":"v2.0.6","body":"- Progression"},
            {"tag_name":"v2.0.10","body":""},
            {"tag_name":"v2.0.5","body":"- Texte"},
            {"tag_name":"v2.0.8","body":"brouillon","draft":true}]""")
        org.junit.Assert.assertEquals("Version 2.0.10\n\nVersion 2.0.7\n- Moins de place\n\nVersion 2.0.6\n- Progression",
            app.fichiers.update.Updater.changelog(json, "2.0.5"))
        org.junit.Assert.assertEquals("", app.fichiers.update.Updater.changelog(json, "2.0.10"))
    }
}
