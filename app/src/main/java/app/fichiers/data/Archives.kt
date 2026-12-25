package app.fichiers.data

import com.github.junrar.Archive as RarArchive
import com.github.junrar.exception.UnsupportedRarVersionException
import com.github.junrar.exception.UnsupportedRarEncryptedException
import com.github.junrar.exception.WrongPasswordException
import com.github.junrar.exception.RarException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

data class ArchiveEntry(val path: String, val size: Long, val isDir: Boolean, val modified: Long)

/** Archive chiffrée : il faut un mot de passe (ou le bon). */
class PasswordNeededException(val wrong: Boolean) : IOException(if (wrong) "Mot de passe incorrect" else "Mot de passe requis")

/** Lecture et création d'archives (zip, 7z, rar, tar, gz, bz2, xz). */
object Archives {

    private enum class Format { ZIP, SEVEN_Z, RAR, TAR, TAR_GZ, TAR_BZ2, TAR_XZ, GZ, BZ2, XZ }

    private fun format(file: File): Format? {
        val n = file.name.lowercase(Locale.ROOT)
        return when {
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> Format.TAR_GZ
            n.endsWith(".tar.bz2") || n.endsWith(".tbz2") -> Format.TAR_BZ2
            n.endsWith(".tar.xz") || n.endsWith(".txz") -> Format.TAR_XZ
            n.endsWith(".zip") -> Format.ZIP
            n.endsWith(".7z") -> Format.SEVEN_Z
            n.endsWith(".rar") -> Format.RAR
            n.endsWith(".tar") -> Format.TAR
            n.endsWith(".gz") -> Format.GZ
            n.endsWith(".bz2") -> Format.BZ2
            n.endsWith(".xz") -> Format.XZ
            else -> null
        }
    }

    fun supported(file: File) = format(file) != null

    /** Nom du dossier d'extraction : « photos.tar.gz » → « photos ». */
    fun baseName(file: File): String {
        val n = file.name
        val lower = n.lowercase(Locale.ROOT)
        val ext = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".7z", ".rar", ".tar", ".gz", ".bz2", ".xz")
            .firstOrNull { lower.endsWith(it) } ?: return n
        return n.dropLast(ext.length).ifBlank { n }
    }

    /**
     * Fichier d'arrivée d'une entrée, en refusant toute sortie du dossier (« ../../ », chemins absolus) :
     * une archive piégée ne peut rien écrire ailleurs.
     */
    fun safeTarget(destDir: File, entryName: String): File {
        val clean = entryName.replace('\\', '/').trimStart('/')
        val target = File(destDir, clean)
        if (!Fs.isInside(target, destDir)) throw IOException("Chemin interdit dans l'archive : $entryName")
        return target
    }

    // ---------------------------------------------------------------- Contenu

    fun list(file: File, password: String? = null): List<ArchiveEntry> = when (format(file)) {
        Format.ZIP -> openZip(file).use { zip ->
            zip.entries.toList().map { ArchiveEntry(it.name, it.size.coerceAtLeast(0), it.isDirectory, it.lastModifiedDate?.time ?: 0) }
        }
        Format.SEVEN_Z -> openSevenZ(file, password).use { z ->
            z.entries.map { ArchiveEntry(it.name, if (it.isDirectory) 0 else it.size, it.isDirectory, runCatching { it.lastModifiedDate.time }.getOrDefault(0)) }
        }
        Format.RAR -> openRar(file, password).use { rar ->
            rar.fileHeaders.map { ArchiveEntry(it.fileName.replace('\\', '/'), it.fullUnpackSize, it.isDirectory, it.mTime?.time ?: 0) }
        }
        Format.TAR, Format.TAR_GZ, Format.TAR_BZ2, Format.TAR_XZ -> tarStream(file, format(file)!!).use { tar ->
            buildList {
                while (true) {
                    val e = tar.nextEntry ?: break
                    add(ArchiveEntry(e.name, e.size, e.isDirectory, e.modTime?.time ?: 0))
                }
            }
        }
        Format.GZ, Format.BZ2, Format.XZ -> listOf(ArchiveEntry(baseName(file), -1, false, file.lastModified()))
        null -> throw IOException("Format d'archive non pris en charge")
    }

    // ---------------------------------------------------------------- Extraction

    /**
     * Extrait dans [destDir] (créé au besoin) ; [only] : chemins à extraire (null = tout).
     * Renvoie les fichiers créés. [onBytes] reçoit les octets écrits.
     */
    fun extract(
        file: File,
        destDir: File,
        password: String? = null,
        only: Set<String>? = null,
        onBytes: (Long) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): List<File> {
        if (!destDir.isDirectory && !destDir.mkdirs()) throw IOException("Impossible de créer ${destDir.name}")
        val created = mutableListOf<File>()
        fun wanted(name: String) = only == null || only.any { name == it || name.startsWith(it.trimEnd('/') + "/") }
        fun write(name: String, isDir: Boolean, modified: Long, input: () -> InputStream) {
            if (!wanted(name)) return
            if (cancelled()) throw Fs.CancelledException()
            val target = safeTarget(destDir, name)
            if (isDir) { target.mkdirs(); return }
            target.parentFile?.mkdirs()
            try {
                input().let { src -> target.outputStream().use { out -> pipe(src, out, onBytes, cancelled) } }
            } catch (t: Throwable) {
                target.delete(); throw t
            }
            if (modified > 0) target.setLastModified(modified)
            created += target
        }
        when (val f = format(file)) {
            Format.ZIP -> openZip(file).use { zip ->
                for (e in zip.entries.toList()) {
                    if (!e.isDirectory && !zip.canReadEntryData(e)) {
                        throw IOException(if (e.generalPurposeBit.usesEncryption()) "Archive protégée par mot de passe : ce chiffrement zip n'est pas pris en charge (essaie le 7z)" else "Méthode de compression non prise en charge")
                    }
                    write(e.name, e.isDirectory, e.lastModifiedDate?.time ?: 0) { zip.getInputStream(e) }
                }
            }
            Format.SEVEN_Z -> openSevenZ(file, password).use { z ->
                try {
                    while (true) {
                        val e = z.nextEntry ?: break
                        write(e.name, e.isDirectory, runCatching { e.lastModifiedDate.time }.getOrDefault(0)) { z.getInputStream(e) }
                    }
                } catch (e: org.apache.commons.compress.PasswordRequiredException) {
                    // Noms lisibles, contenu chiffré : le mot de passe n'est réclamé qu'ici
                    throw PasswordNeededException(wrong = password != null)
                } catch (e: IOException) {
                    if (password != null && e !is Fs.CancelledException && (e is org.tukaani.xz.XZIOException || e.message.orEmpty().contains("checksum", ignoreCase = true))) throw PasswordNeededException(wrong = true)
                    throw e
                }
            }
            Format.RAR -> openRar(file, password).use { rar ->
                for (h in rar.fileHeaders) {
                    val name = h.fileName.replace('\\', '/')
                    if (!wanted(name)) continue
                    if (cancelled()) throw Fs.CancelledException()
                    val target = safeTarget(destDir, name)
                    if (h.isDirectory) { target.mkdirs(); continue }
                    target.parentFile?.mkdirs()
                    try {
                        target.outputStream().use { out -> rar.extractFile(h, CountingOutput(out, onBytes, cancelled)) }
                    } catch (t: Throwable) {
                        target.delete()
                        if (t is WrongPasswordException || (h.isEncrypted && t is RarException)) throw PasswordNeededException(wrong = password != null)
                        if (t is RarException) throw IOException("Archive RAR endommagée")
                        throw t
                    }
                    h.mTime?.time?.let { target.setLastModified(it) }
                    created += target
                }
            }
            Format.TAR, Format.TAR_GZ, Format.TAR_BZ2, Format.TAR_XZ -> tarStream(file, f).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    if (e.isSymbolicLink || e.isLink) continue // jamais de lien : il pourrait pointer hors du dossier
                    write(e.name, e.isDirectory, e.modTime?.time ?: 0) { NonClosing(tar) }
                }
            }
            Format.GZ, Format.BZ2, Format.XZ -> {
                val stream = BufferedInputStream(file.inputStream())
                val decoded = when (f) {
                    Format.GZ -> GzipCompressorInputStream(stream, true)
                    Format.BZ2 -> BZip2CompressorInputStream(stream, true)
                    else -> XZCompressorInputStream(stream, true)
                }
                decoded.use { write(baseName(file), false, file.lastModified()) { NonClosing(it) } }
            }
            null -> throw IOException("Format d'archive non pris en charge")
        }
        return created
    }

    // ---------------------------------------------------------------- Création (zip)

    /** Crée un zip contenant [sources] (dossiers compris, chemins relatifs à leur dossier parent). */
    fun compress(sources: List<File>, zipFile: File, onBytes: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        try {
            ZipArchiveOutputStream(zipFile).use { zip ->
                zip.setEncoding("UTF-8")
                zip.setCreateUnicodeExtraFields(ZipArchiveOutputStream.UnicodeExtraFieldPolicy.ALWAYS)
                fun add(f: File, name: String) {
                    if (cancelled()) throw Fs.CancelledException()
                    if (Fs.isSymlink(f) || f.canonicalPath == zipFile.canonicalPath) return
                    if (f.isDirectory) {
                        zip.putArchiveEntry(ZipArchiveEntry(f, "$name/"))
                        zip.closeArchiveEntry()
                        f.listFiles()?.sortedBy { it.name }?.forEach { add(it, "$name/${it.name}") }
                    } else {
                        zip.putArchiveEntry(ZipArchiveEntry(f, name))
                        f.inputStream().use { pipe(it, zip, onBytes, cancelled) }
                        zip.closeArchiveEntry()
                    }
                }
                sources.forEach { add(it, it.name) }
                zip.finish()
            }
        } catch (t: Throwable) {
            zipFile.delete(); throw t
        }
    }

    // ---------------------------------------------------------------- Outils

    private fun openZip(file: File): ZipFile = ZipFile.builder().setFile(file).get()

    private fun openSevenZ(file: File, password: String?): SevenZFile {
        val b = SevenZFile.builder().setFile(file)
        if (password != null) b.setPassword(password.toCharArray())
        return try {
            b.get()
        } catch (e: org.apache.commons.compress.PasswordRequiredException) {
            throw PasswordNeededException(wrong = password != null)
        } catch (e: IOException) {
            // En-têtes chiffrés avec un mauvais mot de passe : erreur de lecture
            if (password != null) throw PasswordNeededException(wrong = true) else throw e
        }
    }

    private fun openRar(file: File, password: String?): RarArchive = try {
        if (password != null) RarArchive(file, password) else RarArchive(file)
    } catch (e: UnsupportedRarVersionException) {
        throw IOException("Les archives RAR 5 ne sont pas prises en charge (seulement RAR 4). Essaie de les convertir en 7z ou zip.")
    } catch (e: WrongPasswordException) {
        throw PasswordNeededException(wrong = true)
    } catch (e: UnsupportedRarEncryptedException) {
        throw PasswordNeededException(wrong = password != null)
    } catch (e: RarException) {
        throw IOException("Archive RAR illisible")
    }

    private fun tarStream(file: File, f: Format): TarArchiveInputStream {
        val raw = BufferedInputStream(file.inputStream())
        val decoded: InputStream = when (f) {
            Format.TAR_GZ -> GzipCompressorInputStream(raw, true)
            Format.TAR_BZ2 -> BZip2CompressorInputStream(raw, true)
            Format.TAR_XZ -> XZCompressorInputStream(raw, true)
            else -> raw
        }
        return TarArchiveInputStream(decoded)
    }

    private fun pipe(input: InputStream, out: OutputStream, onBytes: (Long) -> Unit, cancelled: () -> Boolean) {
        val buf = ByteArray(128 * 1024)
        while (true) {
            if (cancelled()) throw Fs.CancelledException()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            onBytes(n.toLong())
        }
    }

    /** Flux d'une entrée qui ne referme pas l'archive entière. */
    private class NonClosing(private val inner: InputStream) : InputStream() {
        override fun read() = inner.read()
        override fun read(b: ByteArray, off: Int, len: Int) = inner.read(b, off, len)
        override fun close() {}
    }

    private class CountingOutput(private val out: OutputStream, private val onBytes: (Long) -> Unit, private val cancelled: () -> Boolean) : OutputStream() {
        override fun write(b: Int) { out.write(b); onBytes(1) }
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (cancelled()) throw Fs.CancelledException()
            out.write(b, off, len); onBytes(len.toLong())
        }
    }
}
