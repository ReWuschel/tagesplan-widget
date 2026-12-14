package de.rewuschel.tagesplan

import android.app.Activity
import android.app.DatePickerDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Base for the journal screens: page frame in the app's portal look (top bar,
 * yellow band, content column) built in code, plus the optional app lock.
 */
abstract class Screen : Activity() {
    protected lateinit var content: LinearLayout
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
            text = "Tagesplan"; typeface = resources.getFont(R.font.nunito_800); textSize = 22f; setTextColor(INK)
        })
        page.addView(bar, LinearLayout.LayoutParams(MATCH, dp(64)))

        val band = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(YELLOW); setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        bandTitle = TextView(this).apply { typeface = resources.getFont(R.font.nunito_800); textSize = 20f; setTextColor(INK) }
        bandSub = TextView(this).apply { textSize = 15f; setTextColor(INK); setPadding(0, dp(2), 0, 0) }
        band.addView(bandTitle); band.addView(bandSub)
        page.addView(band)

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
        if (locked && !isFinishing && Lock.needed(this)) {
            val km = getSystemService(KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            val ask = km.createConfirmDeviceCredentialIntent("Tagesplan", "Tagebuch entsperren")
            if (ask != null) startActivityForResult(ask, REQ_UNLOCK) else Lock.unlocked()
        }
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

    // ---- building blocks -------------------------------------------------

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    fun section(title: String): TextView = TextView(this).apply {
        text = title; isAllCaps = true; typeface = resources.getFont(R.font.nunito_800); textSize = 15f
        setTextColor(INK); setBackgroundColor(0xFFE5E7EB.toInt()); setPadding(dp(20), dp(14), dp(20), dp(14))
    }.also { content.addView(it, lp(top = 24)) }

    fun hint(text: String, parent: ViewGroup = content): TextView = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(GRAY); setPadding(dp(20), dp(10), dp(20), 0)
    }.also { parent.addView(it) }

    fun label(text: String, parent: ViewGroup = content, size: Float = 15f, bold: Boolean = true): TextView = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(INK)
        if (bold) typeface = resources.getFont(R.font.nunito_800)
        setPadding(dp(20), dp(14), dp(20), 0)
    }.also { parent.addView(it) }

    fun button(text: String, plain: Boolean = false, parent: ViewGroup = content, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            setBackgroundResource(if (plain) R.drawable.btn_plain else R.drawable.btn_yellow)
            typeface = resources.getFont(R.font.nunito_800); isAllCaps = true; letterSpacing = 0.04f
            setTextColor(INK); textSize = 14f; stateListAnimator = null
            setOnClickListener { onClick() }
        }.also { parent.addView(it, lp(h = dp(52), top = 10, side = 16)) }

    fun field(hint: String, value: String = "", lines: Int = 1, parent: ViewGroup = content): EditText = EditText(this).apply {
        this.hint = hint; setText(value); setBackgroundResource(R.drawable.field)
        setPadding(dp(14), dp(12), dp(14), dp(12)); setTextColor(INK); setHintTextColor(0xFF9CA3AF.toInt()); textSize = 16f
        if (lines > 1) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = lines; gravity = Gravity.TOP or Gravity.START
        } else {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
    }.also { parent.addView(it, lp(top = 10, side = 16)) }

    fun column(parent: ViewGroup = content): LinearLayout =
        LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { parent.addView(it, lp()) }

    fun lp(w: Int = MATCH, h: Int = WRAP, top: Int = 0, side: Int = 0) = LinearLayout.LayoutParams(w, h).apply {
        topMargin = dp(top); marginStart = dp(side); marginEnd = dp(side)
    }

    /** Day bar "‹  Montag, 14.12.  ›" with a date picker on tap. Never past today. */
    fun dayBar(parent: ViewGroup, day: () -> String, onChange: (String) -> Unit): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(YELLOW)
        }
        val title = TextView(this).apply {
            typeface = resources.getFont(R.font.nunito_800); textSize = 17f; setTextColor(INK); gravity = Gravity.CENTER
            setOnClickListener { pickDay(day()) { onChange(it) } }
        }
        fun arrow(text: String, step: Int, desc: String) = TextView(this).apply {
            this.text = text; textSize = 26f; setTextColor(INK); gravity = Gravity.CENTER; contentDescription = desc
            setOnClickListener {
                val d = Days.plus(day(), step)
                if (d <= Days.today()) onChange(d)
            }
        }
        row.addView(arrow("‹", -1, "Tag davor"), LinearLayout.LayoutParams(dp(52), dp(52)))
        row.addView(title, LinearLayout.LayoutParams(0, dp(52), 1f))
        row.addView(arrow("›", 1, "Tag danach"), LinearLayout.LayoutParams(dp(52), dp(52)))
        parent.addView(row, lp(top = 16, side = 16))
        return title
    }

    fun pickDay(current: String, onPick: (String) -> Unit) {
        val cal = Calendar.getInstance()
        runCatching { cal.time = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).parse(current)!! }
        DatePickerDialog(this, { _, y, m, d ->
            onPick(String.format(Locale.ROOT, "%04d-%02d-%02d", y, m + 1, d))
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    fun bold(): Typeface = resources.getFont(R.font.nunito_800)
    val accentTint: ColorStateList get() = ColorStateList.valueOf(0xFFE0B400.toInt())

    companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val INK = 0xFF111827.toInt()
        const val GRAY = 0xFF6B7280.toInt()
        const val YELLOW = 0xFFFFCC00.toInt()
        const val PALE = 0xFFFFF4C2.toInt()
        private const val REQ_UNLOCK = 41

        fun go(ctx: Context, cls: Class<out Activity>, vararg extras: Pair<String, String>) =
            ctx.startActivity(Intent(ctx, cls).apply { extras.forEach { (k, v) -> putExtra(k, v) } })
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

    fun unlocked() { unlockedAt = System.currentTimeMillis() }
    fun left() { leftAt = System.currentTimeMillis() }
}
