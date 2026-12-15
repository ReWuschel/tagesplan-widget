package de.rewuschel.tagesplan

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tab "Plan": login form, or the day plan with refresh, widget and update actions. */
class PlanPage(host: LoginActivity) : Page(host) {
    private var status = ""
    private var busy = false
    private var draftEmail = ""
    /** Kept in memory only, never in saved state. */
    private var draftPassword = ""

    override fun save(out: android.os.Bundle) { if (draftEmail.isNotEmpty()) out.putString("email", draftEmail) }
    override fun restore(state: android.os.Bundle) { draftEmail = state.getString("email") ?: "" }

    override fun render() {
        val creds = Store.creds(act)
        Updates.available(act)?.let { name ->
            button("Update $name herunterladen") { updateNow() }
        }
        if (creds == null) renderLogin() else renderPlan()
        val msg = status.ifEmpty { if (creds != null) Store.error(act) ?: "" else "" }
        if (msg.isNotEmpty()) TextView(act).apply {
            text = msg; setTextColor(0xFFDC2626.toInt()); setPadding(dp(20), dp(12), dp(20), 0)
        }.also { content.addView(it) }
    }

    override fun resumed() {
        host.scope.launch {
            val before = Updates.available(act)
            withContext(Dispatchers.IO) { Updates.check(act) }
            if (Updates.available(act) != before && host.tab == LoginActivity.Tab.PLAN) host.render()
        }
    }

    private fun renderLogin() {
        band("Mein Therapieplan als Widget", "Melde dich mit deinen Zugangsdaten vom Patientenportal an.")
        val email = field("E-Mail / Benutzername", draftEmail,
            type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        email.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS)
        val password = field("Passwort", draftPassword, type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        password.setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
        // The page is rebuilt on every resume (e.g. back from a password manager): keep what was typed.
        email.addTextChangedListener(watch { draftEmail = it })
        password.addTextChangedListener(watch { draftPassword = it })
        button(if (busy) "Melde an …" else "Anmelden") { if (!busy) login(email, password) }
        hint("Deine Zugangsdaten bleiben verschlüsselt auf diesem Handy und gehen nur an das Portal.")
        hint("Tagebuch, Notizen, Ziele und Krisenplan gehen auch ohne Anmeldung.")
    }

    private fun renderPlan() {
        val view = DayView.load(act)
        val count = when (view.entries.size) { 0 -> "Keine Termine"; 1 -> "1 Termin"; else -> "${view.entries.size} Termine" }
        band(Days.relative(view.day) + " · " + Days.long(view.day).substringAfter(", "),
            count + if (view.hiddenCount > 0) " · ${view.hiddenCount} ausgeblendet" else "")
        val journal = runCatching { Vault.journal(act) }.getOrDefault(Journal())
        renderRows(view, journal)
        val at = Store.updatedAt(act)
        if (at > 0) hint("Stand ${Days.clock(at)} · aktualisiert alle 30 Min. · Termin antippen für Notizen")
        button(if (busy) "Lädt …" else "Aktualisieren", plain = true) { if (!busy) refresh() }
        val mgr = AppWidgetManager.getInstance(act)
        if (mgr.getAppWidgetIds(ComponentName(act, PlanWidgetProvider::class.java)).isEmpty()) {
            button("Widget zum Startbildschirm") { pinWidget() }
        }
        if (!Notify.planAlertsOn(act)) button("Benachrichtigungen erlauben", plain = true) { askNotify(openSettings = true) }
    }

    private fun renderRows(view: DayView, journal: Journal) {
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        content.addView(box, lp(top = 16, side = 16))
        if (view.entries.isEmpty()) {
            box.addView(TextView(act).apply {
                text = "Keine Termine"; setPadding(dp(16), dp(16), dp(16), dp(16)); setTextColor(GRAY); setBackgroundColor(ROW1)
            })
            return
        }
        val inf = LayoutInflater.from(act)
        view.entries.forEachIndexed { i, e ->
            val row = inf.inflate(R.layout.widget_item, box, false)
            val state = view.state(i)
            val marked = state == RowState.NOW || state == RowState.NEXT
            row.setBackgroundColor(if (marked) PALE else if (i % 2 == 0) ROW1 else ROW2)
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
                host.select(LoginActivity.Tab.NOTES, android.os.Bundle().apply { putString(LoginActivity.EXTRA_TARGET, e.title) })
            }
            box.addView(row)
        }
    }

    private fun login(emailField: EditText, passwordField: EditText) {
        val e = emailField.text.toString().trim()
        val p = passwordField.text.toString()
        draftEmail = e
        if (e.isEmpty() || p.isEmpty()) { status = "E-Mail und Passwort eingeben"; host.render(); return }
        draftPassword = ""
        status = ""
        busy = true
        host.render()
        Store.saveCreds(act, e, p)
        host.scope.launch {
            var msg = ""
            try {
                Refresh.run(act, notify = false)
                Refresh.schedule(act)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: LoginException) {
                Store.clear(act)
                msg = ex.message ?: "Anmeldung fehlgeschlagen"
            } catch (ex: Exception) {
                Store.clear(act)
                msg = "Netzwerkfehler: ${ex.message}"
            }
            busy = false
            status = msg
            host.render()
            if (msg.isEmpty()) askNotify()
        }
    }

    private fun refresh() {
        busy = true
        status = ""
        host.render()
        host.scope.launch {
            runCatching { Refresh.run(act) }
            busy = false
            host.render()
        }
    }

    private fun pinWidget() {
        val mgr = AppWidgetManager.getInstance(act)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(act, PlanWidgetProvider::class.java), null, null)
        } else {
            status = "Startbildschirm lange drücken → Widgets → Tagesplan"
            host.render()
        }
    }

    /** First time: system permission dialog. After a refusal Android won't show it again, so open settings. */
    fun askNotify(openSettings: Boolean = false) {
        if (Notify.planAlertsOn(act)) return
        val prefs = act.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !Notify.allowed(act) && !prefs.getBoolean("askedNotify", false)) {
            prefs.edit().putBoolean("askedNotify", true).apply()
            act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else if (openSettings) {
            act.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, act.packageName))
        }
    }

    /** Install the newer version now if allowed, else open the release page. */
    private fun updateNow() {
        if (!Updates.canInstall(act)) {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.PAGE)))
            return
        }
        status = "Lädt Update …"
        host.render()
        host.scope.launch {
            val ok = withContext(Dispatchers.IO) { Updates.fetch()?.let { Updates.install(act, it) } ?: false }
            status = ""
            if (!ok) act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.PAGE)))
            host.render()
        }
    }

    private fun watch(set: (String) -> Unit) = object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) = set(s?.toString() ?: "")
    }
}
