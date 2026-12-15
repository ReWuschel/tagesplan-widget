package de.rewuschel.tagesplan

import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backup file for the journal and the plan archive, sealed with a password the user
 * chooses (the phone's Keystore key cannot leave the phone). Layout:
 * "TPLB1", iterations (4 bytes), salt (16), IV (12), AES-256-GCM ciphertext of JSON.
 * Key: PBKDF2-HMAC-SHA256. Without the password the file cannot be read by anyone.
 */
object Backup {
    private val MAGIC = "TPLB1".toByteArray()
    const val ITERATIONS = 600_000
    const val MIN_PASSWORD = 8

    class WrongPassword : Exception("Falsches Passwort")
    class NotABackup : Exception("Keine Tagebuch-Sicherung")

    data class Content(val journal: Journal, val archive: Map<String, List<Entry>>, val created: Long)

    fun encode(c: Content): String = JSONObject()
        .put("app", "tagesplan").put("v", 1).put("created", c.created)
        .put("journal", c.journal.toJson())
        .put("archive", JSONObject(Archive.encode(c.archive)))
        .toString()

    fun decode(json: String): Content {
        val o = JSONObject(json)
        if (o.optString("app") != "tagesplan") throw NotABackup()
        return Content(
            Journal.fromJson(o.optJSONObject("journal") ?: JSONObject()),
            Archive.decode(o.optJSONObject("archive")?.toString()),
            o.optLong("created"),
        )
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun seal(c: Content, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val body = cipher.doFinal(encode(c).toByteArray(Charsets.UTF_8))
        return ByteBuffer.allocate(MAGIC.size + 4 + 16 + 12 + body.size)
            .put(MAGIC).putInt(iterations).put(salt).put(iv).put(body).array()
    }

    fun open(bytes: ByteArray, password: CharArray): Content {
        val head = MAGIC.size + 4 + 16 + 12
        if (bytes.size <= head + 16 || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw NotABackup()
        val buf = ByteBuffer.wrap(bytes, MAGIC.size, bytes.size - MAGIC.size)
        val iterations = buf.int
        if (iterations !in 10_000..5_000_000 && iterations != TEST_ITERATIONS) throw NotABackup()
        val salt = ByteArray(16).also { buf.get(it) }
        val iv = ByteArray(12).also { buf.get(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val plain = try {
            cipher.doFinal(bytes, head, bytes.size - head)
        } catch (e: AEADBadTagException) {
            throw WrongPassword()
        }
        return decode(String(plain, Charsets.UTF_8))
    }

    /** Low iteration count accepted only so unit tests stay fast. */
    internal const val TEST_ITERATIONS = 1_000
}
