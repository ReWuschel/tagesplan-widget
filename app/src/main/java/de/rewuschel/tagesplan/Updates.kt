package de.rewuschel.tagesplan

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Updates from the GitHub releases of this repo. Each release carries version.json
 * and Tagesplan.apk. When the user allowed "install unknown apps" for Tagesplan, the
 * APK is downloaded and handed to the system installer: from the second self-update on
 * (Android 12+) without any tap, before that with one tap on a notification. Android
 * only accepts the APK if it is signed with the same key as the installed app.
 */
object Updates {
    const val REPO = "ReWuschel/tagesplan-widget"
    const val PAGE = "https://github.com/$REPO/releases/latest"
    private const val BASE = "https://github.com/$REPO/releases/latest/download/"
    private const val EVERY_MS = 6 * 60 * 60 * 1000L

    data class Info(val code: Long, val name: String, val notes: String)

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    fun installedCode(ctx: Context): Long {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }

    fun fetch(): Info? = runCatching {
        http.newCall(Request.Builder().url(BASE + "version.json").header("Cache-Control", "no-cache").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = JSONObject(r.body!!.string())
            Info(o.getLong("versionCode"), o.optString("versionName"), o.optString("notes"))
        }
    }.getOrNull()

    /** Allowed to hand APKs to the installer ("Unbekannte Apps installieren" for Tagesplan). */
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Called from the background refresh and on app open; checks at most every 6 hours. */
    fun check(ctx: Context, force: Boolean = false) {
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("updateCheckedAt", 0) < EVERY_MS) return
        val info = fetch() ?: return
        prefs.edit().putLong("updateCheckedAt", now)
            .putLong("latestCode", info.code).putString("latestName", info.name).apply()
        if (info.code <= installedCode(ctx)) return
        // One automatic install attempt per version; if it fails or the user cancels, fall back to the notification.
        if (canInstall(ctx) && prefs.getLong("installTried", 0) < info.code) {
            prefs.edit().putLong("installTried", info.code).apply()
            if (install(ctx, info)) return
        }
        if (prefs.getLong("updateNotified", 0) < info.code && Notify.allowed(ctx)) {
            prefs.edit().putLong("updateNotified", info.code).apply()
            Notify.update(ctx, info)
        }
    }

    /** Newer version known from the last check, or null. */
    fun available(ctx: Context): String? {
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        return if (prefs.getLong("latestCode", 0) > installedCode(ctx)) prefs.getString("latestName", "") else null
    }

    /** Downloads the APK, checks package and version, and commits an installer session. */
    fun install(ctx: Context, info: Info): Boolean {
        val apk = File(ctx.cacheDir, "update.apk")
        try {
            http.newCall(Request.Builder().url(BASE + "Tagesplan.apk").build()).execute().use { r ->
                if (!r.isSuccessful) return false
                apk.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
            }
            @Suppress("DEPRECATION")
            val archive = ctx.packageManager.getPackageArchiveInfo(apk.path, 0) ?: return false
            val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else @Suppress("DEPRECATION") archive.versionCode.toLong()
            if (archive.packageName != ctx.packageName || code <= installedCode(ctx)) return false

            val installer = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(ctx.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { s ->
                    s.openWrite("Tagesplan.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        s.fsync(out)
                    }
                    // Mutable: the installer adds the status extras. Explicit intent to our own receiver.
                    val status = PendingIntent.getBroadcast(
                        ctx, 7, Intent(ctx, InstallReceiver::class.java).putExtra("name", info.name),
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    s.commit(status.intentSender)
                }
            } catch (e: Exception) {
                installer.abandonSession(id)
                return false
            }
            return true
        } catch (e: Exception) {
            return false
        } finally {
            apk.delete()
        }
    }
}

/** Result of an installer session started by [Updates.install]. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val name = intent.getStringExtra("name") ?: ""
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                if (LoginActivity.visible) {
                    runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { Notify.installReady(ctx, confirm, name) }
                } else {
                    Notify.installReady(ctx, confirm, name)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // MY_PACKAGE_REPLACED re-arms alarms in the new version.
            else -> {
                // Failed or cancelled: show the plain "update available" notification with the download link.
                val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
                val code = prefs.getLong("latestCode", 0)
                if (prefs.getLong("updateNotified", 0) < code && Notify.allowed(ctx)) {
                    prefs.edit().putLong("updateNotified", code).apply()
                    Notify.update(ctx, Updates.Info(code, name, ""))
                }
            }
        }
    }
}
