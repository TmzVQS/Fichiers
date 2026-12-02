package app.fichiers.vault

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Fichier du coffre illisible : altéré, tronqué, ou mauvaise clé. */
class VaultCorruptException(message: String) : IOException(message)

/**
 * Chiffrement du coffre-fort : AES-256-GCM par blocs de 64 Ko.
 *
 * Format : « FCV1 » | version (1 octet) | préfixe aléatoire (8 octets) | blocs chiffrés.
 * Chaque bloc a son propre nonce (préfixe + numéro du bloc) et ses données associées
 * (numéro + « dernier bloc ? ») : on ne peut ni réordonner, ni couper, ni modifier un fichier sans
 * que la lecture échoue. Les gros fichiers (vidéos) passent sans tout charger en mémoire.
 */
object VaultCrypto {

    const val CHUNK = 64 * 1024
    private const val TAG_BYTES = 16
    private val MAGIC = byteArrayOf('F'.code.toByte(), 'C'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
    private const val VERSION: Byte = 1
    const val KEY_BYTES = 32
    const val PBKDF2_ITERATIONS = 210_000

    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }
    fun newSalt(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    /** Clé dérivée d'un code (PBKDF2-HMAC-SHA256). */
    fun deriveKey(secret: CharArray, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): ByteArray {
        val spec = PBEKeySpec(secret, salt, iterations, KEY_BYTES * 8)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // ---------------------------------------------------------------- Petits contenus (clé, index)

    /** nonce (12) | chiffré+tag. */
    fun seal(plain: ByteArray, key: ByteArray): ByteArray {
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return nonce + c.doFinal(plain)
    }

    fun open(sealed: ByteArray, key: ByteArray): ByteArray {
        if (sealed.size < 12 + TAG_BYTES) throw VaultCorruptException("Donnée trop courte")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
        return try {
            c.doFinal(sealed, 12, sealed.size - 12)
        } catch (e: GeneralSecurityException) {
            throw VaultCorruptException("Clé incorrecte ou donnée altérée")
        }
    }

    // ---------------------------------------------------------------- Fichiers (flux)

    fun encrypt(input: InputStream, output: OutputStream, key: ByteArray, onBytes: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        val prefix = ByteArray(8).also { random.nextBytes(it) }
        output.write(MAGIC)
        output.write(VERSION.toInt())
        output.write(prefix)
        val k = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        var index = 0
        var current = readUpTo(input, CHUNK)
        while (true) {
            if (cancelled()) throw IOException("Annulé")
            // Lecture d'avance : savoir si ce bloc est le dernier
            val next = if (current.size == CHUNK) readUpTo(input, CHUNK) else ByteArray(0)
            val last = next.isEmpty()
            cipher.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, nonce(prefix, index)))
            cipher.updateAAD(aad(index, last))
            output.write(cipher.doFinal(current))
            onBytes(current.size.toLong())
            if (last) break
            current = next
            index++
        }
        output.flush()
    }

    fun decrypt(input: InputStream, output: OutputStream, key: ByteArray, onBytes: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        val header = readUpTo(input, 13)
        if (header.size < 13 || !header.copyOfRange(0, 4).contentEquals(MAGIC)) throw VaultCorruptException("Ce n'est pas un fichier du coffre")
        if (header[4] != VERSION) throw VaultCorruptException("Version de coffre inconnue")
        val prefix = header.copyOfRange(5, 13)
        val k = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val full = CHUNK + TAG_BYTES
        var index = 0
        var current = readUpTo(input, full)
        if (current.isEmpty()) throw VaultCorruptException("Fichier tronqué")
        while (true) {
            if (cancelled()) throw IOException("Annulé")
            val next = if (current.size == full) readUpTo(input, full) else ByteArray(0)
            val last = next.isEmpty()
            cipher.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, nonce(prefix, index)))
            cipher.updateAAD(aad(index, last))
            val plain = try {
                cipher.doFinal(current)
            } catch (e: GeneralSecurityException) {
                throw VaultCorruptException("Fichier altéré, tronqué ou mauvaise clé")
            }
            output.write(plain)
            onBytes(plain.size.toLong())
            if (last) break
            current = next
            index++
        }
        output.flush()
    }

    fun encryptBytes(plain: ByteArray, key: ByteArray): ByteArray =
        ByteArrayOutputStream().also { encrypt(plain.inputStream(), it, key) }.toByteArray()

    fun decryptBytes(data: ByteArray, key: ByteArray): ByteArray =
        ByteArrayOutputStream().also { decrypt(data.inputStream(), it, key) }.toByteArray()

    private fun nonce(prefix: ByteArray, index: Int): ByteArray = ByteBuffer.allocate(12).put(prefix).putInt(index).array()

    private fun aad(index: Int, last: Boolean): ByteArray = ByteBuffer.allocate(5).putInt(index).put(if (last) 1 else 0).array()

    /** Lit jusqu'à [n] octets (moins seulement en fin de flux). */
    private fun readUpTo(input: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(buf, off, n - off)
            if (r < 0) break
            off += r
        }
        return if (off == n) buf else buf.copyOf(off)
    }
}
