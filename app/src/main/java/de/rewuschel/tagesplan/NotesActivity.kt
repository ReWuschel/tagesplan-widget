package de.rewuschel.tagesplan

import android.app.AlertDialog
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.UUID

/**
 * Notes for coming appointments ("what I want to bring up"). Each note belongs to
 * an appointment type from the plan, or is general. Open notes show in the app's
 * plan list and in the reminder; after the talk they are marked as discussed.
 */
class NotesActivity : Screen() {
    private var target = ""
    private var day = Days.today()
    private lateinit var targetBtn: TextView
    private lateinit var dayBtn: TextView
    private lateinit var text: EditText
    private lateinit var openBox: LinearLayout
    private lateinit var doneBox: LinearLayout

    override fun build() {
        target = intent.getStringExtra(EXTRA_TARGET) ?: ""
        bandTitle.text = "Notizen für Gespräche"
        bandSub.text = "Was du im nächsten Termin ansprechen willst. Offene Notizen stehen im Plan beim Termin."

        section("Neue Notiz")
        targetBtn = chooser { pickTarget() }
        text = field("Das möchte ich ansprechen …", lines = 3)
        dayBtn = chooser { pickDay(day) { day = it; showForm() } }
        button("Notiz speichern") { add() }
        showForm()

        section("Offen")
        openBox = column()
        section("Besprochen")
        doneBox = column()
        render()
    }

    private fun chooser(onClick: () -> Unit): TextView = TextView(this).apply {
        textSize = 15f; setTextColor(INK); gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.btn_plain); setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { onClick() }
    }.also { content.addView(it, lp(h = dp(48), top = 10, side = 16)) }

    private fun showForm() {
        targetBtn.text = "Für: " + targetName(target) + "  ▾"
        dayBtn.text = "Datum: " + Days.full(day) + (if (day == Days.today()) " (heute)" else "") + "  ▾"
    }

    /** Appointment types from the plan, most frequent first, plus types that already have notes. */
    private fun targets(): List<String> {
        val known = Store.knownTypes(this).entries.sortedWith(compareBy({ -it.value }, { it.key.lowercase() })).map { it.key }
        val used = Vault.journal(this).notes.map { it.target }.filter { it.isNotEmpty() }
        return listOf("") + (known + used).distinct()
    }

    private fun pickTarget() {
        val list = targets()
        AlertDialog.Builder(this)
            .setTitle("Für welchen Termin?")
            .setItems(list.map { targetName(it) }.toTypedArray()) { _, i -> target = list[i]; showForm() }
            .show()
    }

    private fun add() {
        val t = text.text.toString().trim()
        if (t.isEmpty()) { text.error = "Bitte etwas eintragen"; return }
        Vault.editJournal(this) { it.withNote(Note(UUID.randomUUID().toString(), day, target, t, "", System.currentTimeMillis())) }
        text.setText("")
        day = Days.today()
        showForm()
        render()
    }

    private fun render() {
        val j = Vault.journal(this)
        val plan = Plan.decode(Store.planJson(this))
        openBox.removeAllViews()
        val open = j.notes.filter { it.done.isEmpty() }.groupBy { it.target }
        if (open.isEmpty()) hint("Keine offenen Notizen.", openBox)
        // The chosen appointment type first, then by the next date it is on the plan.
        val order = open.keys.sortedWith(compareBy({ it != target }, { Notes.next(plan, it)?.let { e -> e.date + e.start } ?: "9" }, { it }))
        for (t in order) {
            val next = Notes.next(plan, t)
            label(targetName(t), openBox)
            if (next != null) hint("Nächster Termin: ${Days.relative(next.date)}, ${Days.short(next.date)} ${next.start}", openBox)
            for (n in j.openNotes(t)) card(n, openBox)
        }
        doneBox.removeAllViews()
        val done = j.notes.filter { it.done.isNotEmpty() }.sortedByDescending { it.done + it.savedAt }
        if (done.isEmpty()) hint("Noch nichts besprochen.", doneBox)
        for (n in done.take(60)) card(n, doneBox)
    }

    private fun card(n: Note, parent: LinearLayout) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(if (n.done.isEmpty()) PALE else 0xFFF3F4F6.toInt())
            setPadding(dp(14), dp(10), dp(14), dp(10)); setOnClickListener { edit(n) }
        }
        box.addView(TextView(this).apply { text = n.text; textSize = 15f; setTextColor(INK) })
        val meta = if (n.done.isEmpty()) "notiert ${Days.full(n.day)}"
        else "${targetName(n.target)} · besprochen ${Days.full(n.done)}"
        box.addView(TextView(this).apply { text = meta; textSize = 12f; setTextColor(GRAY) })
        parent.addView(box, lp(top = 8, side = 16))
    }

    private fun edit(n: Note) {
        val input = EditText(this).apply { setText(n.text); setPadding(dp(20), dp(16), dp(20), dp(16)) }
        val b = AlertDialog.Builder(this).setTitle(targetName(n.target)).setView(input)
            .setPositiveButton("Speichern") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) Vault.editJournal(this) { it.withNote(n.copy(text = t, savedAt = System.currentTimeMillis())) }
                render()
            }
            .setNeutralButton("Löschen") { _, _ -> confirmDelete(n) }
        if (n.done.isEmpty()) {
            b.setNegativeButton("Besprochen") { _, _ ->
                Vault.editJournal(this) { it.withNote(n.copy(done = Days.today(), savedAt = System.currentTimeMillis())) }
                render()
            }
        } else {
            b.setNegativeButton("Wieder offen") { _, _ ->
                Vault.editJournal(this) { it.withNote(n.copy(done = "", savedAt = System.currentTimeMillis())) }
                render()
            }
        }
        b.show()
    }

    private fun confirmDelete(n: Note) {
        AlertDialog.Builder(this).setMessage("Notiz löschen?")
            .setPositiveButton("Löschen") { _, _ -> Vault.editJournal(this) { it.withoutNote(n.id) }; render() }
            .setNegativeButton("Abbrechen", null).show()
    }

    companion object {
        const val EXTRA_TARGET = "target"
        fun targetName(t: String) = t.ifEmpty { "Allgemein" }
    }
}

object Notes {
    /** The next plan entry of this type that has not started yet, or null. */
    fun next(plan: List<Entry>, title: String, today: String = Days.today(), now: String = Days.nowTime()): Entry? =
        plan.filter { it.title == title && (it.date > today || (it.date == today && it.start >= now)) }
            .minWithOrNull(compareBy({ it.date }, { it.start }))
}
