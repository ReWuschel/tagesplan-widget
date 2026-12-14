package de.rewuschel.tagesplan

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class LoginActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var form: View
    private lateinit var account: View
    private lateinit var account2: View
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)
        form = findViewById(R.id.form)
        account = findViewById(R.id.account)
        account2 = findViewById(R.id.account2)
        email = findViewById(R.id.email)
        password = findViewById(R.id.password)
        status = findViewById(R.id.status)

        findViewById<Button>(R.id.login).setOnClickListener { login() }
        findViewById<Button>(R.id.refresh).setOnClickListener { refresh() }
        findViewById<Button>(R.id.pin).setOnClickListener { pinWidget() }
        findViewById<Button>(R.id.notify).setOnClickListener { askNotify(openSettings = true) }
        findViewById<Button>(R.id.logout).setOnClickListener {
            Store.clearAccount(this)
            Refresh.cancel(this)
            PlanWidgetProvider.updateAll(this)
            renderTypes()
            show()
        }
        findViewById<Button>(R.id.update).setOnClickListener { updateNow() }
        findViewById<Button>(R.id.autoupdate).setOnClickListener {
            // Per-app "install unknown apps" switch; needed to hand the downloaded APK to the installer.
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
        buildRemindChoices()
        findViewById<Button>(R.id.portal).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://meinbereich.dbkg.de/mein-therapieplan")))
        }
        show()
    }

    override fun onResume() {
        super.onResume()
        visible = true
        show()
        scope.launch {
            kotlinx.coroutines.withContext(Dispatchers.IO) { Updates.check(this@LoginActivity) }
            showUpdate()
        }
    }

    /** Install the newer version now if allowed, else open the release page. */
    private fun updateNow() {
        if (!Updates.canInstall(this)) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.PAGE)))
            return
        }
        val btn = findViewById<Button>(R.id.update)
        btn.text = "Lädt Update …"
        btn.isEnabled = false
        scope.launch {
            val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                Updates.fetch()?.let { Updates.install(this@LoginActivity, it) } ?: false
            }
            btn.isEnabled = true
            if (!ok) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.PAGE)))
            showUpdate()
        }
    }

    private fun showUpdate() {
        val name = Updates.available(this)
        findViewById<Button>(R.id.update).apply {
            visibility = if (name != null) View.VISIBLE else View.GONE
            text = "Update $name herunterladen"
        }
    }

    private fun buildRemindChoices() {
        val group = findViewById<android.widget.RadioGroup>(R.id.remind)
        val density = resources.displayMetrics.density
        Reminders.CHOICES.forEachIndexed { i, m ->
            val b = android.widget.RadioButton(this).apply {
                id = View.generateViewId()
                text = if (m == 0) "Aus" else "$m"
                tag = m
                buttonDrawable = null
                gravity = android.view.Gravity.CENTER
                setBackgroundResource(R.drawable.seg)
                setTextColor(0xFF111827.toInt())
                typeface = resources.getFont(R.font.nunito_800)
                textSize = 15f
            }
            val lp = android.widget.RadioGroup.LayoutParams(0, (44 * density).toInt(), 1f)
            if (i > 0) lp.marginStart = (6 * density).toInt()
            group.addView(b, lp)
            if (m == Store.remindMinutes(this)) b.isChecked = true
        }
        group.setOnCheckedChangeListener { g, checkedId ->
            val m = g.findViewById<View>(checkedId)?.tag as? Int ?: return@setOnCheckedChangeListener
            Store.setRemindMinutes(this, m)
            Reminders.schedule(this)
            if (m > 0) askNotify()
        }
    }
    override fun onPause() { visible = false; super.onPause() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        /** True while the app screen is in front; the installer dialog may then open directly. */
        @Volatile var visible = false
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        show()
    }

    private fun show() {
        val creds = Store.creds(this)
        form.visibility = if (creds == null) View.VISIBLE else View.GONE
        account.visibility = if (creds == null) View.GONE else View.VISIBLE
        account2.visibility = account.visibility
        status.text = Store.error(this) ?: ""
        val journal = runCatching { Vault.journal(this) }.getOrDefault(Journal())
        renderCompanion(journal)
        val bandTitle = findViewById<TextView>(R.id.band_title)
        val bandSub = findViewById<TextView>(R.id.band_sub)
        if (creds == null) {
            bandTitle.text = "Mein Therapieplan als Widget"
            bandSub.text = "Melde dich mit deinen Zugangsdaten vom Patientenportal an."
            return
        }
        val view = DayView.load(this)
        bandTitle.text = Days.relative(view.day)
        bandSub.text = when (view.entries.size) {
            0 -> "Keine Termine"
            1 -> "1 Termin"
            else -> "${view.entries.size} Termine"
        } + if (view.hiddenCount > 0) " · ${view.hiddenCount} ausgeblendet" else ""
        findViewById<TextView>(R.id.who).text = "Angemeldet als ${creds.first}"
        findViewById<TextView>(R.id.day).text = Days.long(view.day)
        val at = Store.updatedAt(this)
        findViewById<TextView>(R.id.updated).text = if (at > 0) "Stand ${Days.clock(at)} · aktualisiert alle 30 Min." else ""
        findViewById<Button>(R.id.notify).visibility = if (Notify.planAlertsOn(this)) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.autoupdate).visibility = if (Updates.canInstall(this)) View.GONE else View.VISIBLE
        renderRows(view, journal)
        renderTypes()
        showUpdate()
    }

    /** Entry points to the journal screens, with a short state line on each. */
    private fun renderCompanion(j: Journal) {
        val box = findViewById<LinearLayout>(R.id.companion)
        box.removeAllViews()
        val density = resources.displayMetrics.density
        fun add(text: String, plain: Boolean, onClick: () -> Unit) {
            val b = Button(this).apply {
                this.text = text
                setBackgroundResource(if (plain) R.drawable.btn_plain else R.drawable.btn_yellow)
                typeface = resources.getFont(R.font.nunito_800); isAllCaps = true; letterSpacing = 0.04f
                setTextColor(0xFF111827.toInt()); textSize = 14f; stateListAnimator = null
                setOnClickListener { onClick() }
            }
            box.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (52 * density).toInt())
                .apply { topMargin = (10 * density).toInt() })
        }
        val doneToday = j.checkIns.containsKey(Days.today())
        add(if (doneToday) "Heute eingetragen · ändern" else "Wie geht es dir heute?", doneToday) {
            startActivity(Intent(this, CheckInActivity::class.java))
        }
        val open = j.notes.count { it.done.isEmpty() }
        add(if (open > 0) "Notizen für Gespräche · $open offen" else "Notizen für Gespräche", true) {
            startActivity(Intent(this, NotesActivity::class.java))
        }
        add("Verlauf", true) { startActivity(Intent(this, HistoryActivity::class.java)) }
        add("Krisenplan", true) { startActivity(Intent(this, CrisisActivity::class.java)) }

        if (Lock.available(this)) {
            box.addView(CheckBox(this).apply {
                text = "Tagebuch mit Displaysperre schützen"
                textSize = 15f
                setTextColor(0xFF111827.toInt())
                buttonTintList = ColorStateList.valueOf(0xFFE0B400.toInt())
                setPadding(12, 18, 0, 18)
                isChecked = Lock.enabled(this@LoginActivity)
                setOnCheckedChangeListener { _, on -> Lock.setEnabled(this@LoginActivity, on) }
            })
        }
        box.addView(TextView(this).apply {
            text = "Einträge bleiben verschlüsselt nur auf diesem Handy. Keine Cloud, kein Backup: " +
                "deinstallieren oder Handy verlieren löscht sie."
            textSize = 13f
            setTextColor(0xFF6B7280.toInt())
            setPadding((4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt(), 0)
        })
        add("Tagebuch löschen", true) { confirmWipe() }
    }

    private fun confirmWipe() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Tagebuch löschen?")
            .setMessage("Alle Einschätzungen, Notizen, der Krisenplan und alte Pläne werden endgültig gelöscht.")
            .setPositiveButton("Endgültig löschen") { _, _ -> Vault.wipe(this); show() }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun renderRows(view: DayView, journal: Journal) {
        val box = findViewById<LinearLayout>(R.id.rows)
        box.removeAllViews()
        val inf = LayoutInflater.from(this)
        if (view.entries.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "Keine Termine"; setPadding(32, 32, 32, 32); setTextColor(0xFF6B7280.toInt())
                setBackgroundColor(0xFFF9FAFB.toInt())
            })
            return
        }
        view.entries.forEachIndexed { i, e ->
            val row = inf.inflate(R.layout.widget_item, box, false)
            val state = view.state(i)
            val marked = state == RowState.NOW || state == RowState.NEXT
            row.setBackgroundColor(
                when {
                    marked -> 0xFFFFF4C2.toInt()
                    i % 2 == 0 -> 0xFFF9FAFB.toInt()
                    else -> 0xFFF3F4F6.toInt()
                }
            )
            row.findViewById<View>(R.id.mark).visibility = if (marked) View.VISIBLE else View.INVISIBLE
            row.findViewById<TextView>(R.id.tag).apply {
                visibility = if (marked) View.VISIBLE else View.GONE
                text = if (state == RowState.NOW) "JETZT" else "ALS NÄCHSTES"
            }
            row.findViewById<TextView>(R.id.time).text = e.start.ifEmpty { "–" }
            row.findViewById<TextView>(R.id.time_end).apply { text = e.end; visibility = if (e.end.isEmpty()) View.GONE else View.VISIBLE }
            row.findViewById<TextView>(R.id.what).text = e.title
            val notes = journal.openNotes(e.title).size
            val noteText = when (notes) { 0 -> ""; 1 -> "1 Notiz offen"; else -> "$notes Notizen offen" }
            val sub = listOf(e.place, e.note, noteText).filter { it.isNotBlank() }.joinToString(" · ")
            row.findViewById<TextView>(R.id.where).apply {
                text = sub; visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE; maxLines = 6
            }
            row.alpha = if (state == RowState.DONE) 0.5f else 1f
            // Tap a row to write or read notes for this kind of appointment.
            row.setOnClickListener {
                startActivity(Intent(this, NotesActivity::class.java).putExtra(NotesActivity.EXTRA_TARGET, e.title))
            }
            box.addView(row)
        }
    }

    private fun renderTypes() {
        val box = findViewById<LinearLayout>(R.id.types)
        box.removeAllViews()
        val hidden = Store.hidden(this)
        val types = Store.knownTypes(this).entries.sortedWith(compareBy({ -it.value }, { it.key.lowercase() }))
        for ((title, days) in types) {
            box.addView(CheckBox(this).apply {
                text = if (days > 1) "$title  ·  an $days Tagen" else title
                textSize = 15f
                setTextColor(0xFF111827.toInt())
                buttonTintList = ColorStateList.valueOf(0xFFE0B400.toInt())
                setPadding(12, 18, 0, 18)
                isChecked = title !in hidden
                setOnCheckedChangeListener { _, checked ->
                    Store.setHidden(this@LoginActivity, title, !checked)
                    PlanWidgetProvider.updateAll(this@LoginActivity)
                    Reminders.schedule(this@LoginActivity)
                    show()
                }
            })
        }
    }

    private fun pinWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, PlanWidgetProvider::class.java), null, null)
        } else {
            status.text = "Startbildschirm lange drücken → Widgets → Tagesplan"
        }
    }

    /** First time: system permission dialog. After a refusal Android won't show it again, so open settings. */
    private fun askNotify(openSettings: Boolean = false) {
        if (Notify.planAlertsOn(this)) return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !Notify.allowed(this) && !prefs.getBoolean("askedNotify", false)) {
            prefs.edit().putBoolean("askedNotify", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else if (openSettings) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun login() {
        val e = email.text.toString().trim()
        val p = password.text.toString()
        if (e.isEmpty() || p.isEmpty()) { status.text = "E-Mail und Passwort eingeben"; return }
        status.text = "Melde an …"
        Store.saveCreds(this, e, p)
        scope.launch {
            var msg = ""
            try {
                Refresh.run(this@LoginActivity, notify = false)
                Refresh.schedule(this@LoginActivity)
                password.setText("")
            } catch (ex: kotlinx.coroutines.CancellationException) {
                throw ex
            } catch (ex: LoginException) {
                Store.clear(this@LoginActivity)
                msg = ex.message ?: "Anmeldung fehlgeschlagen"
            } catch (ex: Exception) {
                Store.clear(this@LoginActivity)
                msg = "Netzwerkfehler: ${ex.message}"
            }
            show()
            if (msg.isNotEmpty()) status.text = msg else askNotify()
        }
    }

    private fun refresh() {
        status.text = "Lädt …"
        scope.launch {
            runCatching { Refresh.run(this@LoginActivity) }
            show()
        }
    }
}
