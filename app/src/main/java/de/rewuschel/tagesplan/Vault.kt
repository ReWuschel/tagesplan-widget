package de.rewuschel.tagesplan

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted files for the journal and the plan archive. AES-256-GCM with a key
 * that lives in the Android Keystore and never leaves it. File layout:
 * version byte, 12-byte IV, ciphertext. Writes go to a temp file and are renamed
 * into place, so a crash mid-write keeps the previous version.
 *
 * All reads and writes go through one lock: the app screens and the background
 * refresh run in the same process.
 */
object Vault {
    private const val ALIAS = "journal-v1"
    private const val VERSION: Byte = 1
    private const val JOURNAL = "journal.bin"
    private const val ARCHIVE = "archive.bin"
    private val lock = Any()

    private fun existingKey(): SecretKey? =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(ALIAS, null) as? SecretKey

    private fun key(): SecretKey {
        existingKey()?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun file(ctx: Context, name: String) = File(ctx.applicationContext.filesDir, name)

    /**
     * Decrypted text, or null when there is no file. A file that can never be read again
     * (bad header, key gone, authentication failed) is moved aside and null returned, so
     * the app starts empty instead of overwriting it. Any other error (I/O, a Keystore
     * hiccup) is thrown: the caller must not go on as if the journal were empty.
     */
    private fun read(ctx: Context, name: String): String? {
        val f = file(ctx, name)
        if (!f.exists()) return null
        val bytes = f.readBytes()
        val k = existingKey()
        if (bytes.size <= 13 || bytes[0] != VERSION || k == null) return moveAside(ctx, name)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, bytes, 1, 12))
        return try {
            String(c.doFinal(bytes, 13, bytes.size - 13), Charsets.UTF_8)
        } catch (e: javax.crypto.AEADBadTagException) {
            moveAside(ctx, name)
        }
    }

    private fun moveAside(ctx: Context, name: String): String? {
        file(ctx, name).renameTo(file(ctx, "$name.unreadable-${System.currentTimeMillis()}"))
        return null
    }

    /** Decode the file's text; text that decrypts but does not parse is moved aside too. */
    private fun <T> load(ctx: Context, name: String, decode: (String?) -> T): T {
        val text = read(ctx, name)
        return try {
            decode(text)
        } catch (e: org.json.JSONException) {
            moveAside(ctx, name)
            decode(null)
        }
    }

    private fun write(ctx: Context, name: String, text: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val body = c.doFinal(text.toByteArray(Charsets.UTF_8))
        val tmp = file(ctx, "$name.tmp")
        tmp.outputStream().use { out ->
            out.write(byteArrayOf(VERSION)); out.write(c.iv); out.write(body)
            out.fd.sync()
        }
        if (!tmp.renameTo(file(ctx, name))) throw java.io.IOException("rename failed")
    }

    fun journal(ctx: Context): Journal = synchronized(lock) { load(ctx, JOURNAL, Journal::decode) }

    /** Read, change and write back the journal in one step. Returns the new journal. */
    fun editJournal(ctx: Context, change: (Journal) -> Journal): Journal = synchronized(lock) {
        val next = change(load(ctx, JOURNAL, Journal::decode))
        write(ctx, JOURNAL, next.toJson().toString())
        next
    }

    fun archive(ctx: Context): Map<String, List<Entry>> = synchronized(lock) { load(ctx, ARCHIVE, Archive::decode) }

    /** Fold the current plan cache into the archive. */
    fun archivePlan(ctx: Context, plan: List<Entry>, today: String) = synchronized(lock) {
        val old = load(ctx, ARCHIVE, Archive::decode)
        val next = Archive.update(old, plan, today)
        if (next != old) write(ctx, ARCHIVE, Archive.encode(next))
    }

    /** Journal and archive together, for a backup. */
    fun snapshot(ctx: Context): Backup.Content = synchronized(lock) {
        Backup.Content(load(ctx, JOURNAL, Journal::decode), load(ctx, ARCHIVE, Archive::decode), System.currentTimeMillis())
    }

    /** Merge a restored backup into what is on the phone (see Journal.merge). */
    fun restore(ctx: Context, b: Backup.Content) = synchronized(lock) {
        // Archive first: if the journal write then fails, a retry is harmless (merge is idempotent).
        val a = Archive.merge(load(ctx, ARCHIVE, Archive::decode), b.archive)
        write(ctx, ARCHIVE, Archive.encode(a))
        val j = Journal.merge(load(ctx, JOURNAL, Journal::decode), b.journal)
        write(ctx, JOURNAL, j.toJson().toString())
    }

    /** Delete the journal and the plan archive for good. */
    fun wipe(ctx: Context) = synchronized(lock) {
        ctx.applicationContext.filesDir.listFiles()
            ?.filter { it.name.startsWith(JOURNAL) || it.name.startsWith(ARCHIVE) }
            ?.forEach { it.delete() }
    }
}
