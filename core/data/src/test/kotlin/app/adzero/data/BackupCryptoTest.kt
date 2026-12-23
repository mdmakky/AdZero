package app.adzero.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCryptoTest {
    private val plain = """{"format":"adzero-backup","version":1}"""
    private val password = "correct horse".toCharArray()

    private fun sealed() = BackupCrypto.encrypt(plain, password, iterations = 100_000)

    private fun refused(bytes: ByteArray, pw: CharArray = password): String = try {
        BackupCrypto.decrypt(bytes, pw)
        fail("accepted")
        ""
    } catch (e: BackupException) {
        e.errors.single()
    }

    private fun edit(key: String, value: Any): ByteArray =
        JSONObject(String(sealed())).put(key, value).toString().toByteArray()

    @Test
    fun roundTripsAndIsRecognised() {
        val bytes = sealed()
        assertTrue(BackupCrypto.isEncrypted(bytes))
        assertFalse(BackupCrypto.isEncrypted(plain.toByteArray()))
        assertFalse(BackupCrypto.isEncrypted("not json".toByteArray()))
        assertEquals(plain, BackupCrypto.decrypt(bytes, password))
        assertFalse("plaintext must not appear", String(bytes).contains("adzero-backup\""))
    }

    @Test
    fun twoEncryptionsDiffer() {
        val a = JSONObject(String(sealed()))
        val b = JSONObject(String(sealed()))
        assertTrue(a.getString("salt") != b.getString("salt") && a.getString("iv") != b.getString("iv"))
    }

    @Test
    fun wrongPasswordAndChangedFileAreRefused() {
        assertTrue(refused(sealed(), "wrong password".toCharArray()).startsWith("Wrong password"))
        val data = JSONObject(String(sealed())).getString("data")
        val flipped = (if (data[0] == 'A') 'B' else 'A') + data.substring(1)
        assertTrue(refused(edit("data", flipped)).startsWith("Wrong password"))
        // A changed header is associated data, so it fails like a wrong password.
        assertTrue(refused(edit("iterations", 100_001)).startsWith("Wrong password"))
    }

    @Test
    fun refusesWhatItCannotOpen() {
        assertTrue(refused(edit("iterations", 50_000_000)).contains("damaged"))
        assertTrue(refused(edit("version", 2)).contains("newer AdZero"))
        assertTrue(refused(edit("cipher", "ROT13")).contains("does not know"))
        assertTrue(refused(edit("extra", 1)).contains("does not know"))
        assertTrue(refused(edit("salt", "!!")).contains("damaged"))
        assertTrue(refused(plain.toByteArray()).contains("not an AdZero encrypted backup"))
    }
}
