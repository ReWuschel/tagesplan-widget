package de.rewuschel.tagesplan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The app's main screen: top bar with the crisis plan always one tap away, a
 * page area, and a bottom tab bar (Plan, Tagebuch, Notizen, Ziele, Mehr).
 * Keeps its old class name so launcher icons and shortcuts stay valid.
 */
class LoginActivity : Activity() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    enum class Tab(val label: String, val icon: Int, val locked: Boolean) {
        PLAN("Plan", R.drawable.tab_plan, false),
        DIARY("Tagebuch", R.drawable.tab_diary, true),
        NOTES("Notizen", R.drawable.tab_notes, true),
        GOALS("Ziele", R.drawable.tab_goals, true),
        MORE("Mehr", R.drawable.tab_more, false),
    }

    private lateinit var scroll: ScrollView
    private lateinit var box: LinearLayout
    private val tabViews = mutableMapOf<Tab, LinearLayout>()
    private val pages = mutableMapOf<Tab, Page>()
    var tab = Tab.PLAN
        private set
    /** Content is hidden until the device credential prompt returns. */
    private var waitingForUnlock = false

    fun pageFor(t: Tab): Page = pages.getOrPut(t) {
        when (t) {
            Tab.PLAN -> PlanPage(this)
            Tab.DIARY -> DiaryPage(this)
            Tab.NOTES -> NotesPage(this)
            Tab.GOALS -> GoalsPage(this)
            Tab.MORE -> MorePage(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.navigationBarColor = 0xFFFFFFFF.toInt()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFFFFFFFF.toInt()); fitsSystemWindows = true
        }
        root.addView(topBar(), LinearLayout.LayoutParams(MATCH, dp(60)))
        scroll = ScrollView(this).apply { isFillViewport = true }
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(28)) }
        scroll.addView(box)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(View(this).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(MATCH, 1))
        root.addView(tabBar(), LinearLayout.LayoutParams(MATCH, dp(68)))
        setContentView(root)

        val saved = savedInstanceState?.getString("tab")?.let { n -> Tab.entries.firstOrNull { it.name == n } }
        // Opened from a notification or a shortcut with a tab: go there.
        val asked = intent.getStringExtra(EXTRA_TAB)?.let { n -> Tab.entries.firstOrNull { it.name == n } }
        tab = saved ?: asked ?: Tab.PLAN
        // Page drafts (a half-typed note, the login e-mail) survive rotation and process death.
        savedInstanceState?.let { b -> for (t in Tab.entries) b.getBundle("page." + t.name)?.let { pageFor(t).restore(it) } }
        select(tab, intent.extras.takeIf { savedInstanceState == null })
        ReflectionReminders.schedule(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        val t = i.getStringExtra(EXTRA_TAB)?.let { n -> Tab.entries.firstOrNull { it.name == n } } ?: return
        select(t, i.extras)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("tab", tab.name)
        for ((t, p) in pages) Bundle().also { p.save(it) }.takeIf { !it.isEmpty }?.let { out.putBundle("page." + t.name, it) }
    }

    private fun topBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(12), 0)
        }
        bar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_calendar); contentDescription = null },
            LinearLayout.LayoutParams(dp(28), dp(28)))
        bar.addView(TextView(this).apply {
            text = "Tagesplan"; typeface = resources.getFont(R.font.nunito_800); textSize = 21f; setTextColor(INK)
            setPadding(dp(10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(TextView(this).apply {
            text = "Krisenplan"; typeface = resources.getFont(R.font.nunito_800); textSize = 14f; setTextColor(INK)
            gravity = Gravity.CENTER; setBackgroundResource(R.drawable.chip); setPadding(dp(14), 0, dp(14), 0)
            contentDescription = "Krisenplan öffnen"
            setOnClickListener { startActivity(Intent(this@LoginActivity, CrisisActivity::class.java)) }
        }, LinearLayout.LayoutParams(WRAP, dp(36)))
        return bar
    }

    private fun tabBar(): View {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xFFFFFFFF.toInt()) }
        for (t in Tab.entries) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                contentDescription = t.label
                setOnClickListener { select(t) }
            }
            val pill = FrameLayout(this)
            pill.addView(ImageView(this).apply { setImageResource(t.icon); contentDescription = null },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            item.addView(pill, LinearLayout.LayoutParams(dp(56), dp(30)))
            item.addView(TextView(this).apply {
                text = t.label; textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0)
            })
            tabViews[t] = item
            bar.addView(item, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
        return bar
    }

    private fun paintTabs() {
        for ((t, item) in tabViews) {
            val on = t == tab
            val pill = item.getChildAt(0) as FrameLayout
            pill.background = if (on) getDrawable(R.drawable.tab_pill) else null
            (pill.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(if (on) INK else 0xFF4B5563.toInt())
            (item.getChildAt(1) as TextView).apply {
                setTextColor(if (on) INK else 0xFF4B5563.toInt())
                typeface = resources.getFont(if (on) R.font.nunito_800 else R.font.nunito_400)
            }
            item.isSelected = on
        }
    }

    /** Switch tab. [args] are passed to the page (e.g. which appointment a note is for). */
    fun select(t: Tab, args: Bundle? = null) {
        if (t != tab) pageFor(tab).leave()
        val changed = t != tab
        tab = t
        pageFor(t).arrive(args)
        paintTabs()
        secure()
        // A credential prompt is already open: its result decides what is shown.
        if (waitingForUnlock) return
        if (t.locked && Lock.ask(this, REQ_UNLOCK)) {
            showLocked()
        } else {
            render()
        }
        if (changed) scroll.scrollTo(0, 0)
    }

    /** Re-draw the current page, e.g. after data changed. */
    fun render() {
        if (waitingForUnlock) return
        box.removeAllViews()
        val p = pageFor(tab)
        p.content = box
        p.render()
    }

    private fun showLocked() {
        waitingForUnlock = true
        box.removeAllViews()
        box.addView(TextView(this).apply {
            text = "Gesperrt"; textSize = 15f; setTextColor(GRAY); gravity = Gravity.CENTER; setPadding(0, dp(80), 0, 0)
        })
    }

    /** Keep diary pages out of screenshots and the recents preview while the app lock is on. */
    private fun secure() {
        if (tab.locked && Lock.enabled(this)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        secure()
        if (waitingForUnlock) return
        if (tab.locked && Lock.ask(this, REQ_UNLOCK)) showLocked() else render()
        pageFor(tab).resumed()
    }

    override fun onPause() {
        visible = false
        pageFor(tab).leave()
        if (!isChangingConfigurations) Lock.left()
        super.onPause()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    @Deprecated("Activity result API of the framework Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_UNLOCK) {
            waitingForUnlock = false
            if (resultCode == RESULT_OK) { Lock.unlocked(); render() }
            else if (tab.locked) select(Tab.PLAN) else render()
            return
        }
        if (requestCode == REQ_CONFIRM) {
            val run = confirmed.also { confirmed = null }
            if (resultCode == RESULT_OK) { Lock.unlocked(); run?.invoke() }
            return
        }
        for (p in pages.values) if (p.result(requestCode, resultCode, data)) return
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        render()
    }

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Action waiting for the device credential (see [confirm]). Dropped if the screen is recreated. */
    private var confirmed: (() -> Unit)? = null

    /**
     * Run a sensitive action (export, turning the lock off, delete) only after the device
     * credential, every time, when the app lock is on. Without the lock it runs at once.
     */
    fun confirm(action: () -> Unit) {
        if (!Lock.enabled(this) || !Lock.available(this)) { action(); return }
        val km = getSystemService(android.app.KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val prompt = km.createConfirmDeviceCredentialIntent("Tagesplan", "Bitte bestätigen")
        if (prompt == null) { action(); return }
        confirmed = action
        @Suppress("DEPRECATION") startActivityForResult(prompt, REQ_CONFIRM)
    }

    companion object {
        /** True while the app screen is in front; the installer dialog may then open directly. */
        @Volatile var visible = false

        const val EXTRA_TAB = "tab"
        const val EXTRA_TARGET = "target"
        const val EXTRA_DAY = "day"
        const val EXTRA_GOAL = "goal"
        private const val REQ_UNLOCK = 42
        private const val REQ_CONFIRM = 43

        /** Intent that opens the app on a tab, reusing the running screen. */
        fun open(ctx: Context, t: Tab, vararg extras: Pair<String, String>): Intent =
            Intent(ctx, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_TAB, t.name)
                .apply { extras.forEach { (k, v) -> putExtra(k, v) } }
    }
}

/** One tab's content. Rebuilt into the host's page area on every [LoginActivity.render]. */
abstract class Page(val host: LoginActivity) : Kit {
    override val act: Activity get() = host
    override lateinit var content: LinearLayout

    /** The tab was selected, with optional arguments. */
    open fun arrive(args: Bundle?) {}
    /** Fill [content]. */
    abstract fun render()
    /** The screen came back to the front. */
    open fun resumed() {}
    /** The tab is left or the app goes to the background: save drafts. */
    open fun leave() {}
    /** Keep drafts across rotation and process death. */
    open fun save(out: Bundle) {}
    open fun restore(state: Bundle) {}
    /** Result of an activity this page started. True when handled. */
    open fun result(requestCode: Int, resultCode: Int, data: Intent?): Boolean = false
}
