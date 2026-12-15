package de.rewuschel.tagesplan

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Base for full-screen journal activities (check-in, crisis plan, one goal):
 * back arrow, yellow band, content column, plus the optional app lock.
 */
abstract class Screen : Activity(), Kit {
    override val act: Activity get() = this
    override lateinit var content: LinearLayout
    protected lateinit var bandTitle: TextView
    protected lateinit var bandSub: TextView

    /** Screens that show diary content ask for the device lock when the user turned it on. */
    protected open val locked = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // With the app lock on, keep diary text out of the recents preview and screenshots.
        if (locked && Lock.enabled(this)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        restore(savedInstanceState)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFFFFFFFF.toInt()); fitsSystemWindows = true; isFillViewport = true
        }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(page)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(20), 0)
        }
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back); contentDescription = "Zurück"
            setPadding(dp(12), dp(12), dp(12), dp(12)); setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(TextView(this).apply {
            text = "Tagesplan"; typeface = bold(); textSize = 22f; setTextColor(INK)
        })
        page.addView(bar, LinearLayout.LayoutParams(MATCH, dp(64)))

        val band = band("", "", page)
        bandTitle = band.getChildAt(0) as TextView
        bandSub = TextView(this).apply { textSize = 15f; setTextColor(INK); setPadding(0, dp(2), 0, 0) }
        band.addView(bandSub)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(32)) }
        page.addView(content)
        setContentView(scroll)
        build()
    }

    /** Read saved screen state before [build]. */
    protected open fun restore(state: Bundle?) {}

    /** Fill [content]. Called once from onCreate. */
    protected abstract fun build()

    override fun onResume() {
        super.onResume()
        if (locked && !isFinishing) Lock.ask(this, REQ_UNLOCK)
    }

    override fun onPause() {
        super.onPause()
        if (!isChangingConfigurations) Lock.left()
    }

    @Deprecated("Activity result API of the framework Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_UNLOCK) return
        if (resultCode == RESULT_OK) Lock.unlocked() else finish()
    }

    companion object {
        const val REQ_UNLOCK = 41
    }
}

/**
 * Optional app lock for the journal. When on, journal screens ask for the device
 * PIN, pattern or fingerprint after the app was in the background for a while.
 * The crisis plan never locks: it must open fast.
 */
object Lock {
    private const val GRACE_MS = 2 * 60_000L
    @Volatile private var unlockedAt = 0L
    @Volatile private var leftAt = 0L

    fun enabled(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("lock", false)
    fun setEnabled(ctx: Context, on: Boolean) =
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("lock", on).apply()

    /** The device has a PIN, pattern, password or biometric set up. */
    fun available(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure

    fun needed(ctx: Context): Boolean {
        if (!enabled(ctx) || !available(ctx)) return false
        if (unlockedAt == 0L) return true
        return leftAt > unlockedAt && System.currentTimeMillis() - leftAt > GRACE_MS
    }

    /** Show the device credential prompt if needed. Returns true when it was shown. */
    fun ask(act: Activity, request: Int): Boolean {
        if (!needed(act)) return false
        val km = act.getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val prompt = km.createConfirmDeviceCredentialIntent("Tagesplan", "Tagebuch entsperren")
        if (prompt == null) { unlocked(); return false }
        @Suppress("DEPRECATION") act.startActivityForResult(prompt, request)
        return true
    }

    fun unlocked() { unlockedAt = System.currentTimeMillis() }
    fun left() { leftAt = System.currentTimeMillis() }
}
