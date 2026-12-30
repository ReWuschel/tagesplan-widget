package de.rewuschel.tagesplan

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.InputType
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tab "Mehr": stay, backup, app lock, reminders, hidden appointment types, account, delete. */
class MorePage(host: LoginActivity) : Page(host) {
    private var status = ""
    private var showAllTypes = false
    /** Password chosen for an export while the file picker is open. */
    private var exportPassword: CharArray? = null

    override fun render() {
        band("Mehr", "Aufenthalt, Sicherung, Einstellungen und Konto.")

        renderStay()

        section("Sicherung")
        val last = Backups.last(act)
        hint(if (last == 0L) "Noch keine Sicherung. Tagebuch, Notizen, Ziele und Krisenplan liegen nur auf diesem Handy."
             else "Letzte Sicherung: ${Days.full(Days.dayOf(last))}")
        hint("Die Sicherung ist eine Datei, mit deinem Passwort verschlüsselt. Speichere sie z. B. in Google Drive. " +
            "Ohne das Passwort kann sie niemand öffnen – auch du nicht.")
        // With the app lock on, exporting, restoring, turning the lock off and deleting need the
        // device credential every time: this tab itself is not locked.
        button("Sicherung erstellen") { host.confirm { askExportPassword() } }
        button("Sicherung einspielen", plain = true) { host.confirm { pickImport() } }
        if (status.isNotEmpty()) label(status, size = 14f)

        section("Schutz")
        if (Lock.available(act)) {
            content.addView(checkbox("Tagebuch, Notizen und Ziele mit Displaysperre schützen", Lock.enabled(act)) { on ->
                if (on) {
                    Lock.setEnabled(act, true); Lock.unlocked(); host.render()
                } else {
                    host.render() // shows the box ticked again until confirmed
                    host.confirm { Lock.setEnabled(act, false); host.render() }
                }
            }, lp(side = 8))
            hint("Fragt nach PIN oder Fingerabdruck, wenn die App länger als 2 Minuten im Hintergrund war. Der Krisenplan bleibt immer offen.")
        } else {
            hint("Richte in den Handy-Einstellungen eine Displaysperre ein, dann kannst du das Tagebuch damit schützen.")
        }

        section("Erinnerung vor Terminen")
        hint("Benachrichtigung vor jedem (nicht ausgeblendeten) Termin.")
        segments(Reminders.CHOICES.map { it to if (it == 0) "Aus" else "$it" }, Store.remindMinutes(act)) { m ->
            Store.setRemindMinutes(act, m)
            Reminders.schedule(act)
            if (m > 0) (host.pageFor(LoginActivity.Tab.PLAN) as PlanPage).askNotify()
            host.render()
        }

        renderTypes()

        section("Konto")
        val creds = Store.creds(act)
        if (creds == null) {
            hint("Nicht angemeldet. Anmelden kannst du im Tab „Plan“.")
        } else {
            label("Angemeldet als ${creds.first}", bold = false)
            if (!Notify.planAlertsOn(act)) button("Benachrichtigungen erlauben", plain = true) {
                (host.pageFor(LoginActivity.Tab.PLAN) as PlanPage).askNotify(openSettings = true)
            }
            if (!Updates.canInstall(act)) button("Automatische Updates erlauben", plain = true) {
                // Per-app "install unknown apps" switch; needed to hand the downloaded APK to the installer.
                act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")))
            }
            button("Portal im Browser öffnen", plain = true) {
                act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://meinbereich.dbkg.de/mein-therapieplan")))
            }
            button("Abmelden", plain = true) {
                Store.clearAccount(act)
                Refresh.cancel(act)
                PlanWidgetProvider.updateAll(act)
                host.render()
            }
            hint("Abmelden löscht nur die Zugangsdaten und den Plan, nicht dein Tagebuch.")
        }

        section("Daten löschen")
        hint("Löscht Einschätzungen, Notizen, Ziele, Reflexionen, Aufenthalt, Krisenplan und alte Pläne auf diesem Handy.")
        button("Tagebuch löschen", plain = true) { host.confirm { confirmWipe() } }

        footer()
    }

    private fun renderStay() {
        section("Aufenthalt")
        val stay = Vault.journal(act).stay
        if (!stay.isSet()) {
            hint("Trag deine Ankunft ein. Die Abreise wird auf 5 Wochen gesetzt, du kannst sie ändern oder verlängern.")
            button("Ankunft eintragen") { pickDay(Days.today(), max = "") { d -> saveStay { it.withArrival(d) } } }
            return
        }
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(row, lp(top = 12, side = 16))
        fun date(name: String, day: String, start: Int, onClick: () -> Unit) {
            val box = card(row, onClick = onClick)
            box.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(start) }
            cardText(name, box, 12f, GRAY)
            cardText(Days.full(day), box, 17f, bold = true)
            cardText("Antippen zum Ändern", box, 12f, GRAY)
        }
        date("Ankunft", stay.arrival, 0) { pickDay(stay.arrival, max = "") { d -> saveStay { it.withArrival(d) } } }
        date("Abreise", stay.departure, 8) {
            pickDay(stay.departure, min = Days.plus(stay.arrival, 1), max = "") { d -> saveStay { it.copy(departure = d) } }
        }
        val left = Curve.daysBetween(Days.today(), stay.departure)
        hint(stay.length() + when {
            Days.today() < stay.arrival || left < 0 -> ""
            left == 0 -> " · Abreise heute"
            left == 1 -> " · noch 1 Tag"
            else -> " · noch $left Tage"
        })
        button("+ 2 Wochen verlängern") { saveStay { it.extended() } }

        label("Reflexionsfragen: wie oft?")
        segments(Stay.PACES, stay.pace) { p -> saveStay { it.copy(pace = p) } }
        val rounds = stay.rounds()
        hint(if (rounds.isEmpty()) "Keine Erinnerung. Die Fragen findest du trotzdem im Tab „Ziele“."
             else "Erinnerung gegen 18 Uhr: " + rounds.joinToString(", ") { Days.short(it) })
        button("Aufenthalt entfernen", plain = true) {
            AlertDialog.Builder(act).setMessage("Ankunft und Abreise entfernen? Deine Antworten bleiben.")
                .setPositiveButton("Entfernen") { _, _ -> saveStay { it.copy(arrival = "", departure = "") } }
                .setNegativeButton("Abbrechen", null).show()
        }
    }

    private fun saveStay(change: (Stay) -> Stay) {
        val s = Vault.editJournal(act) { it.copy(stay = change(it.stay).copy(savedAt = System.currentTimeMillis())) }.stay
        ReflectionReminders.stayChanged(act)
        if (s.rounds().isNotEmpty()) (host.pageFor(LoginActivity.Tab.PLAN) as PlanPage).askNotify()
        host.render()
    }

    private fun checkbox(text: String, on: Boolean, onChange: (Boolean) -> Unit) = CheckBox(act).apply {
        this.text = text; textSize = 15f; setTextColor(INK); buttonTintList = accentTint
        setPadding(dp(8), dp(12), 0, dp(12)); isChecked = on
        setOnCheckedChangeListener { _, c -> onChange(c) }
    }

    private fun renderTypes() {
        val types = Store.knownTypes(act).entries.sortedWith(compareBy({ -it.value }, { it.key.lowercase() }))
        if (types.isEmpty()) return
        val hidden = Store.hidden(act)
        section("Termine ausblenden")
        hint("Häkchen weg = im Widget und in der Erinnerung ausgeblendet. ${hidden.size} von ${types.size} ausgeblendet.")
        val shown = if (showAllTypes) types else types.take(8)
        for ((title, days) in shown) {
            content.addView(checkbox(if (days > 1) "$title  ·  an $days Tagen" else title, title !in hidden) { on ->
                Store.setHidden(act, title, !on)
                PlanWidgetProvider.updateAll(act)
                Reminders.schedule(act)
            }, lp(side = 8))
        }
        if (types.size > 8) {
            button(if (showAllTypes) "Weniger zeigen" else "Alle ${types.size} zeigen", plain = true) {
                showAllTypes = !showAllTypes; host.render()
            }
        }
    }

    private fun footer() {
        val f = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF3C3C3C.toInt()); setPadding(dp(20), dp(20), dp(20), dp(20)) }
        f.addView(TextView(act).apply { text = "Inoffizielle App"; typeface = bold(); textSize = 14f; setTextColor(0xFFFFFFFF.toInt()) })
        f.addView(TextView(act).apply {
            text = act.getString(R.string.disclaimer) + "\n\nVersion " + act.packageManager.getPackageInfo(act.packageName, 0).versionName
            textSize = 13f; setTextColor(0xFFD1D5DB.toInt()); setPadding(0, dp(4), 0, 0)
        })
        content.addView(f, lp(top = 32))
    }

    private fun confirmWipe() {
        AlertDialog.Builder(act)
            .setTitle("Tagebuch löschen?")
            .setMessage("Alle Einschätzungen, Notizen, Ziele, Reflexionen, der Aufenthalt, der Krisenplan und alte Pläne werden endgültig gelöscht.")
            .setPositiveButton("Endgültig löschen") { _, _ -> Vault.wipe(act); ReflectionReminders.stayChanged(act); host.render() }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    // ---- backup ----------------------------------------------------------

    private fun passwordField(parent: LinearLayout, hint: String) =
        field(hint, parent = parent, type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

    private fun askExportPassword() {
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), 0) }
        val p1 = passwordField(box, "Passwort (mind. ${Backup.MIN_PASSWORD} Zeichen)")
        val p2 = passwordField(box, "Passwort wiederholen")
        hint("Schreib es dir auf. Ohne Passwort ist die Sicherung verloren.", box)
        val d = AlertDialog.Builder(act).setTitle("Sicherung verschlüsseln").setView(box)
            .setPositiveButton("Weiter", null).setNegativeButton("Abbrechen", null).create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val a = p1.text.toString()
                when {
                    a.length < Backup.MIN_PASSWORD -> p1.error = "Mindestens ${Backup.MIN_PASSWORD} Zeichen"
                    a != p2.text.toString() -> p2.error = "Passwörter sind verschieden"
                    else -> {
                        exportPassword = a.toCharArray()
                        d.dismiss()
                        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_TITLE, "Tagebuch-Sicherung-${Days.today()}.tpb")
                        @Suppress("DEPRECATION") act.startActivityForResult(i, REQ_EXPORT)
                    }
                }
            }
        }
        d.show()
    }

    private fun pickImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        @Suppress("DEPRECATION") act.startActivityForResult(i, REQ_IMPORT)
    }

    override fun result(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
            REQ_EXPORT -> {
                val pw = exportPassword.also { exportPassword = null }
                val uri = data?.data
                when {
                    resultCode != Activity.RESULT_OK || uri == null -> pw?.fill(' ')
                    pw != null -> export(uri, pw)
                    else -> {
                        // The screen was recreated while the file picker was open and the password
                        // (kept in memory only) is gone. Remove the empty file the picker created.
                        runCatching { android.provider.DocumentsContract.deleteDocument(act.contentResolver, uri) }
                        status = "Sicherung abgebrochen. Bitte noch einmal erstellen."
                        host.render()
                    }
                }
            }
            REQ_IMPORT -> {
                val uri = data?.data
                if (resultCode == Activity.RESULT_OK && uri != null) askImportPassword(uri)
            }
            else -> return false
        }
        return true
    }

    private fun export(uri: Uri, pw: CharArray) {
        status = "Sicherung wird verschlüsselt …"
        host.render()
        host.scope.launch {
            status = try {
                withContext(Dispatchers.Default) {
                    val bytes = Backup.seal(Vault.snapshot(act), pw)
                    val out = act.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("Datei nicht beschreibbar")
                    out.use { it.write(bytes) }
                    Backups.mark(act)
                }
                "Sicherung gespeichert."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                "Sicherung fehlgeschlagen: ${e.message}"
            } finally {
                pw.fill(' ')
            }
            host.render()
        }
    }

    private fun askImportPassword(uri: Uri) {
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), 0) }
        val p = passwordField(box, "Passwort der Sicherung")
        AlertDialog.Builder(act).setTitle("Sicherung öffnen").setView(box)
            .setPositiveButton("Öffnen") { _, _ -> import(uri, p.text.toString().toCharArray()) }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun import(uri: Uri, pw: CharArray) {
        status = "Sicherung wird geöffnet …"
        host.render()
        host.scope.launch {
            val content = try {
                withContext(Dispatchers.Default) {
                    val input = act.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Datei nicht lesbar")
                    // A backup is small; refuse anything large instead of running out of memory.
                    val bytes = input.use { it.readNBytesCompat(MAX_BACKUP + 1) }
                    if (bytes.size > MAX_BACKUP) throw Backup.NotABackup()
                    Backup.open(bytes, pw)
                }
            } catch (e: Backup.WrongPassword) {
                status = "Falsches Passwort."; host.render(); return@launch
            } catch (e: Backup.NotABackup) {
                status = "Diese Datei ist keine Tagebuch-Sicherung."; host.render(); return@launch
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Sicherung nicht lesbar: ${e.message}"; host.render(); return@launch
            } finally {
                pw.fill(' ')
            }
            status = ""
            host.render()
            val j = content.journal
            val msg = "Vom ${Days.full(Days.dayOf(content.created))}: ${j.checkIns.size} Tage, ${j.notes.size} Notizen, " +
                (if (j.goals.size == 1) "1 Ziel" else "${j.goals.size} Ziele") +
                (when (j.reflections.size) { 0 -> ""; 1 -> ", 1 Reflexion"; else -> ", ${j.reflections.size} Reflexionen" }) + (if (j.crisis != Crisis()) ", Krisenplan" else "") + ", ${content.archive.size} Plan-Tage.\n\n" +
                "Mit dem Stand auf diesem Handy zusammenführen? Bei doppelten Einträgen gewinnt der neuere. " +
                "Was du seit der Sicherung gelöscht hast, kommt dabei zurück."
            AlertDialog.Builder(act).setTitle("Sicherung einspielen").setMessage(msg)
                .setPositiveButton("Zusammenführen") { _, _ ->
                    status = try {
                        Vault.restore(act, content); ReflectionReminders.stayChanged(act); "Sicherung eingespielt."
                    } catch (e: Exception) {
                        "Einspielen fehlgeschlagen: ${e.message}"
                    }
                    host.render()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }
    }

    companion object {
        private const val REQ_EXPORT = 51
        private const val REQ_IMPORT = 52
        private const val MAX_BACKUP = 50 * 1024 * 1024
    }
}

/** When the last backup was made, and a gentle reminder when it is due. */
object Backups {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun last(ctx: Context): Long = prefs(ctx).getLong("lastBackup", 0)
    fun mark(ctx: Context) = prefs(ctx).edit().putLong("lastBackup", System.currentTimeMillis()).apply()

    /** A hint line for the diary tab, or null when no reminder is due. */
    fun nudge(ctx: Context, j: Journal): String? {
        val last = last(ctx)
        val entries = j.checkIns.size + j.notes.size + j.goals.size + j.reflections.size
        return when {
            last == 0L && entries >= 5 -> "Noch keine Sicherung. Unter „Mehr“ kannst du eine verschlüsselte Sicherung anlegen."
            last > 0L && Curve.daysBetween(Days.dayOf(last), Days.today()) >= 14 && entries > 0 ->
                "Letzte Sicherung vor über zwei Wochen. Unter „Mehr“ neu sichern."
            else -> null
        }
    }
}

/** Read at most [limit] bytes (InputStream.readNBytes needs API 33). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
