package de.rewuschel.tagesplan

import android.app.AlertDialog
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.util.UUID

/**
 * The reflection questions for one day (a shorter set before the last round, see [Stay.questions]), with the previous answer below each field.
 * Every question is optional. Answers save on their own when the screen closes.
 */
class ReflectionActivity : Screen() {
    private var day = Days.today()
    private var saved: String? = null
    private var showAll = false
    private var loaded: Reflection? = null
    private val fields = mutableMapOf<String, EditText>()

    override fun restore(state: Bundle?) { 
        saved = state?.getString("day")
        showAll = state?.getBoolean("all") ?: false
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("day", day)
        out.putBoolean("all", showAll)
    }

    override fun build() {
        day = saved ?: intent.getStringExtra(LoginActivity.EXTRA_DAY) ?: Days.today()
        val j = Vault.journal(this)
        loaded = j.reflections[day]
        bandTitle.text = "Reflexionsfragen"
        bandSub.text = Days.long(day) + (if (day == Days.today()) " · Heute" else "") +
            "\nBeantworte, was gerade passt. Leere Felder sind in Ordnung."

        val earlier = j.reflections.values.filter { it.day < day }.sortedByDescending { it.day }
        val asked = j.stay.questions(day)
        val (shown, rest) = Reflection.QUESTIONS.partition { showAll || it in asked || loaded?.answers?.containsKey(it.key) == true }
        val list = column()
        fun add(q: Question) {
            label(q.title, list, size = 16f)
            hint(q.text, list).apply { textSize = 15f; setTextColor(INK); setPadding(dp(20), dp(2), dp(20), 0) }
            fields[q.key] = field("Deine Antwort", loaded?.answers?.get(q.key) ?: "", lines = 3, parent = list).apply { contentDescription = q.text }
            earlier.firstOrNull { q.key in it.answers }?.let { r ->
                hint("Am ${Days.full(r.day)}: ${r.answers[q.key]}", list)
            }
            if (q.key == Reflection.FIRST_STEP) goalButton(fields.getValue(q.key), list)
        }
        shown.forEach(::add)
        if (rest.isNotEmpty()) {
            val more = column()
            hint("Die Fragen zur Zeit danach kommen am Ende deines Aufenthalts dazu.", more)
            button("Alle Fragen zeigen", plain = true, parent = more) {
                showAll = true
                more.visibility = android.view.View.GONE
                rest.forEach(::add)
            }
        }
        button("Fertig") { finish() }
        if (loaded != null) button("Diese Antworten löschen", plain = true) {
            AlertDialog.Builder(this).setMessage("Alle Antworten vom ${Days.full(day)} löschen?")
                .setPositiveButton("Löschen") { _, _ ->
                    fields.clear() // nothing left for onPause to save
                    Vault.editJournal(this) { it.withReflection(Reflection(day, emptyMap(), 0)) }
                    ReflectionReminders.schedule(this)
                    finish()
                }
                .setNegativeButton("Abbrechen", null).show()
        }
    }

    /** Turns the first step into a goal, so it can be rated over time. */
    private fun goalButton(answer: EditText, parent: LinearLayout) {
        button("Als Ziel übernehmen", plain = true, parent = parent) {
            val title = answer.text.toString().trim().replace(Regex("\\s+"), " ")
            if (title.isEmpty()) { answer.error = "Bitte zuerst den Schritt eintragen"; return@button }
            var added = false
            Vault.editJournal(this) { j ->
                if (j.goals.any { it.title == title }) j else {
                    added = true
                    j.withGoal(Goal(UUID.randomUUID().toString(), title, "", Days.today(), "", emptyList(), System.currentTimeMillis()))
                }
            }
            Toast.makeText(this, if (added) "Ziel angelegt" else "Dieses Ziel gibt es schon", Toast.LENGTH_SHORT).show()
        }
    }

    private fun save() {
        if (fields.isEmpty()) return
        // Answers to questions this version does not know (newer backup) stay.
        val other = loaded?.answers.orEmpty().filterKeys { it !in fields }
        val answers = other + fields.mapValues { it.value.text.toString().trim() }.filterValues { it.isNotEmpty() }
        if (answers == loaded?.answers.orEmpty()) return
        val r = Reflection(day, answers, System.currentTimeMillis())
        Vault.editJournal(this) { it.withReflection(r) }
        loaded = r
        ReflectionReminders.schedule(this)
    }

    override fun onPause() {
        save()
        super.onPause()
    }
}
