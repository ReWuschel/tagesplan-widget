package de.rewuschel.tagesplan

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject

/** Credentials live encrypted on the device only. Plan cache and settings are plain. */
object Store {
    @Volatile private var secureCache: SharedPreferences? = null

    /** Built once per process; building it hits the Keystore and is slow. */
    private fun secure(ctx: Context): SharedPreferences = secureCache ?: synchronized(this) {
        secureCache ?: run {
            val app = ctx.applicationContext
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                app, "creds", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).also { secureCache = it }
        }
    }

    fun saveCreds(ctx: Context, email: String, password: String) =
        secure(ctx).edit().putString("email", email).putString("password", password).apply()

    /** Null when logged out, or when the Keystore is not usable (then the user logs in again). */
    fun creds(ctx: Context): Pair<String, String>? {
        val p = runCatching { secure(ctx) }.getOrNull() ?: return null
        val e = p.getString("email", null) ?: return null
        val pw = p.getString("password", null) ?: return null
        return e to pw
    }

    /** Forget only the password, keep the cached plan (background login was rejected). */
    fun clearCreds(ctx: Context) {
        runCatching { secure(ctx).edit().clear().apply() }
    }

    fun clear(ctx: Context) {
        runCatching { secure(ctx).edit().clear().apply() }
        cache(ctx).edit().clear().apply()
    }

    /**
     * Logout: also forget per-account settings (hidden types, seen types, reminders sent).
     * Named one by one: the same file holds the app lock, which must survive a logout.
     */
    fun clearAccount(ctx: Context) {
        clear(ctx)
        settings(ctx).edit().remove("hidden").remove("types").remove("reminded").apply()
    }

    private fun cache(ctx: Context) = ctx.getSharedPreferences("plan", Context.MODE_PRIVATE)

    fun savePlan(ctx: Context, json: String) =
        cache(ctx).edit().putString("json", json).putLong("at", System.currentTimeMillis()).remove("error").apply()

    fun saveError(ctx: Context, msg: String) = cache(ctx).edit().putString("error", msg).apply()

    fun planJson(ctx: Context): String? = cache(ctx).getString("json", null)
    fun updatedAt(ctx: Context): Long = cache(ctx).getLong("at", 0)
    fun error(ctx: Context): String? = cache(ctx).getString("error", null)

    // Entry types: every title ever seen, with the set of days it appeared on.
    private fun settings(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun hidden(ctx: Context): Set<String> = settings(ctx).getStringSet("hidden", emptySet())!!.toSet()

    fun setHidden(ctx: Context, title: String, hide: Boolean) {
        val s = hidden(ctx).toMutableSet()
        if (hide) s.add(title) else s.remove(title)
        settings(ctx).edit().putStringSet("hidden", s).apply()
    }

    /** title -> number of distinct days seen. */
    fun knownTypes(ctx: Context): Map<String, Int> {
        val o = JSONObject(settings(ctx).getString("types", "{}")!!)
        return o.keys().asSequence().associateWith { o.getJSONObject(it).length() }
    }

    fun recordTypes(ctx: Context, entries: List<Entry>) {
        val o = JSONObject(settings(ctx).getString("types", "{}")!!)
        for (e in entries) {
            val days = o.optJSONObject(e.title) ?: JSONObject().also { o.put(e.title, it) }
            days.put(e.date, 1)
        }
        settings(ctx).edit().putString("types", o.toString()).apply()
    }

    fun remindMinutes(ctx: Context): Int = settings(ctx).getInt("remind", 0)
    fun setRemindMinutes(ctx: Context, m: Int) = settings(ctx).edit().putInt("remind", m).apply()

    /** Keys of appointments already reminded; only today and later are kept. */
    fun reminded(ctx: Context): Set<String> = settings(ctx).getStringSet("reminded", emptySet())!!.toSet()

    fun markReminded(ctx: Context, key: String) {
        val today = Days.today()
        val s = reminded(ctx).filter { it.take(10) >= today }.toMutableSet()
        s.add(key)
        settings(ctx).edit().putStringSet("reminded", s).apply()
    }
}
