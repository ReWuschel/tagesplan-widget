package de.rewuschel.tagesplan

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.UUID

/**
 * Tab "Notizen": what I want to bring up in coming appointments. Each note belongs
 * to an appointment type from the plan, or is general. Open notes show on the plan
 * rows and in the reminder; after the talk they are marked as discussed.
 */
class NotesPage(host: LoginActivity) : Page(host) {
    private var target = ""
    private var day = Days.today()
    private var draft = ""
    private var showDone = false

    override fun save(out: Bundle) {
        if (draft.isNotEmpty()) out.putString("draft", draft)
        out.putString("target", target); out.putString("day", day)
    }

    override fun restore(state: Bundle) {
        draft = state.getString("draft") ?: ""
        target = state.getString("target") ?: ""
        day = state.getString("day") ?: Days.today()
    }

    override fun arrive(args: Bundle?) {
        args?.getString(LoginActivity.EXTRA_TARGET)?.let { target = it }
    }

    override fun render() {
        val j = Vault.journal(act)
        val plan = Plan.decode(Store.planJson(act))
        band("Notizen für Gespräche", "Was du im nächsten Termin ansprechen willst. Offene Notizen stehen im Plan beim Termin.")

        chooser("Für: " + targetName(target) + "  ▾") { pickTarget(j) }
        val text = field("Das möchte ich ansprechen …", draft, lines = 3)
        text.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { draft = s?.toString() ?: "" }
        })
        chooser("Datum: " + Days.full(day) + (if (day == Days.today()) " (heute)" else "") + "  ▾") {
            pickDay(day) { day = it; host.render() }
        }
        button("Notiz speichern") { add(text) }

        section("Offen")
        val open = j.notes.filter { it.done.isEmpty() }.groupBy { it.target }
        if (open.isEmpty()) hint("Keine offenen Notizen.")
        // The chosen appointment type first, then by the next date it is on the plan.
        val order = open.keys.sortedWith(compareBy({ it != target }, { Notes.next(plan, it)?.let { e -> e.date + e.start } ?: "9" }, { it }))
        for (t in order) {
            val next = Notes.next(plan, t)
            label(targetName(t))
            if (next != null) hint("Nächster Termin: ${Days.relative(next.date)}, ${Days.short(next.date)} ${next.start}")
            for (n in j.openNotes(t)) noteCard(n)
        }

        val done = j.notes.filter { it.done.isNotEmpty() }.sortedByDescending { it.done + it.savedAt }
        if (done.isNotEmpty()) {
            section("Besprochen (${done.size})")
            if (showDone) {
                for (n in done.take(100)) noteCard(n)
                button("Weniger zeigen", plain = true) { showDone = false; host.render() }
            } else {
                button("Anzeigen", plain = true) { showDone = true; host.render() }
            }
        }
    }

    private fun chooser(text: String, onClick: () -> Unit): TextView = TextView(act).apply {
        this.text = text; textSize = 15f; setTextColor(INK); gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.btn_plain); setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { onClick() }
    }.also { content.addView(it, lp(h = dp(48), top = 12, side = 16)) }

    /** Appointment types from the plan, most frequent first, plus types that already have notes. */
    private fun pickTarget(j: Journal) {
        val known = Store.knownTypes(act).entries.sortedWith(compareBy({ -it.value }, { it.key.lowercase() })).map { it.key }
        val used = j.notes.map { it.target }.filter { it.isNotEmpty() }
        val list = listOf("") + (known + used).distinct()
        AlertDialog.Builder(act)
            .setTitle("Für welchen Termin?")
            .setItems(list.map { targetName(it) }.toTypedArray()) { _, i -> target = list[i]; host.render() }
            .show()
    }

    private fun add(field: EditText) {
        val t = field.text.toString().trim()
        if (t.isEmpty()) { field.error = "Bitte etwas eintragen"; return }
        Vault.editJournal(act) { it.withNote(Note(UUID.randomUUID().toString(), day, target, t, "", System.currentTimeMillis())) }
        draft = ""
        day = Days.today()
        host.render()
    }

    private fun noteCard(n: Note) {
        val box = card(color = if (n.done.isEmpty()) PALE else ROW2, onClick = { edit(n) })
        cardText(n.text, box)
        val meta = if (n.done.isEmpty()) "notiert ${Days.full(n.day)}"
        else "${targetName(n.target)} · besprochen ${Days.full(n.done)}"
        cardText(meta, box, 12f, GRAY)
    }

    private fun edit(n: Note) {
        val input = EditText(act).apply { setText(n.text); setPadding(dp(20), dp(16), dp(20), dp(16)) }
        val b = AlertDialog.Builder(act).setTitle(targetName(n.target)).setView(input)
            .setPositiveButton("Speichern") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) Vault.editJournal(act) { it.withNote(n.copy(text = t, savedAt = System.currentTimeMillis())) }
                host.render()
            }
            .setNeutralButton("Löschen") { _, _ -> confirmDelete(n) }
        if (n.done.isEmpty()) {
            b.setNegativeButton("Besprochen") { _, _ ->
                Vault.editJournal(act) { it.withNote(n.copy(done = Days.today(), savedAt = System.currentTimeMillis())) }
                host.render()
            }
        } else {
            b.setNegativeButton("Wieder offen") { _, _ ->
                Vault.editJournal(act) { it.withNote(n.copy(done = "", savedAt = System.currentTimeMillis())) }
                host.render()
            }
        }
        b.show()
    }

    private fun confirmDelete(n: Note) {
        AlertDialog.Builder(act).setMessage("Notiz löschen?")
            .setPositiveButton("Löschen") { _, _ -> Vault.editJournal(act) { it.withoutNote(n.id) }; host.render() }
            .setNegativeButton("Abbrechen", null).show()
    }

    companion object {
        fun targetName(t: String) = t.ifEmpty { "Allgemein" }
    }
}

object Notes {
    /** The next plan entry of this type that has not started yet, or null. */
    fun next(plan: List<Entry>, title: String, today: String = Days.today(), now: String = Days.nowTime()): Entry? =
        plan.filter { it.title == title && (it.date > today || (it.date == today && it.start >= now)) }
            .minWithOrNull(compareBy({ it.date }, { it.start }))
}
