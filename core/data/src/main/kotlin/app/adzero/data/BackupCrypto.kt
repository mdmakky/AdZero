package app.adzero.data

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONException
import org.json.JSONObject

/**
 * M8: a password-protected wrapper around the plain [BackupCodec] JSON (docs/m8/architecture.md).
 *
 * PBKDF2-HMAC-SHA256 turns the password into an AES-256 key; AES-GCM encrypts and authenticates the backup. Every
 * header field is associated data, so changing any of them fails the tag check like a wrong password. The password
 * is never stored; callers wipe their [CharArray] after use.
 */
object BackupCrypto {
    const val FORMAT = "adzero-backup-encrypted"
    const val VERSION = 1
    const val MIN_PASSWORD = 8

    /** OWASP's PBKDF2-HMAC-SHA256 figure. Stored in the file, so a later version can raise it. */
    const val ITERATIONS = 600_000

    /** A file asking for more could stall the phone; fewer would be a weak or forged file. */
    private const val MIN_ITERATIONS = 100_000
    private const val MAX_ITERATIONS = 5_000_000
    private const val KDF = "PBKDF2-HMAC-SHA256"
    private const val CIPHER = "AES-256-GCM"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val KEYS = setOf("format", "version", "kdf", "iterations", "salt", "cipher", "iv", "data")

    private val random = SecureRandom()

    /** True if [bytes] look like an encrypted backup (its outer JSON says so); says nothing about the password. */
    fun isEncrypted(bytes: ByteArray): Boolean = runCatching {
        JSONObject(String(bytes, Charsets.UTF_8)).optString("format") == FORMAT
    }.getOrDefault(false)

    fun encrypt(plain: String, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iterations, iv)
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val b64 = Base64.getEncoder()
        return JSONObject()
            .put("format", FORMAT).put("version", VERSION).put("kdf", KDF).put("iterations", iterations)
            .put("salt", b64.encodeToString(salt)).put("cipher", CIPHER).put("iv", b64.encodeToString(iv))
            .put("data", b64.encodeToString(data))
            .toString(2).toByteArray(Charsets.UTF_8)
    }

    /** The plain backup JSON inside [bytes]. Throws [BackupException] with a plain-English reason. */
    fun decrypt(bytes: ByteArray, password: CharArray): String {
        val o = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: JSONException) {
            throw BackupException(listOf("This is not an AdZero encrypted backup."))
        }
        if (o.optString("format") != FORMAT) throw BackupException(listOf("This is not an AdZero encrypted backup."))
        if (o.optInt("version", -1) != VERSION) {
            throw BackupException(listOf("This encrypted backup was made by a newer AdZero. Update the app, then try again."))
        }
        if (o.keys().asSequence().any { it !in KEYS } || o.optString("kdf") != KDF || o.optString("cipher") != CIPHER) {
            throw BackupException(listOf("This encrypted backup uses a method this app does not know."))
        }
        val iterations = o.optInt("iterations", -1)
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupException(listOf("This encrypted backup is damaged."))
        val (salt, iv, data) = try {
            val b64 = Base64.getDecoder()
            Triple(b64.decode(o.getString("salt")), b64.decode(o.getString("iv")), b64.decode(o.getString("data")))
        } catch (e: Exception) {
            throw BackupException(listOf("This encrypted backup is damaged."))
        }
        if (salt.size != SALT_BYTES || iv.size != IV_BYTES || data.size > BackupCodec.MAX_BYTES + TAG_BITS / 8) {
            throw BackupException(listOf("This encrypted backup is damaged."))
        }
        return try {
            String(cipher(Cipher.DECRYPT_MODE, password, salt, iterations, iv).doFinal(data), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            // GCM cannot tell a wrong password from a changed file.
            throw BackupException(listOf("Wrong password, or the file was changed after it was saved."))
        } catch (e: GeneralSecurityException) {
            throw BackupException(listOf("This encrypted backup could not be opened on this phone."))
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iterations: Int, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            key.fill(0)
            updateAAD(header(iterations, salt, iv))
        }
    }

    /** Everything but the ciphertext, in a fixed order, as associated data. */
    private fun header(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray {
        val b64 = Base64.getEncoder()
        return "$FORMAT|$VERSION|$KDF|$iterations|${b64.encodeToString(salt)}|$CIPHER|${b64.encodeToString(iv)}".toByteArray()
    }
}
