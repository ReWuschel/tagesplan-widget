package de.rewuschel.tagesplan

import android.app.AlertDialog
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * One goal: rate how close I am (any past day too), see the curve and every
 * rating, rename it, close it when reached or put aside, or delete it.
 */
class GoalActivity : Screen() {
    private lateinit var id: String
    private var day = Days.today()
    private var value: Int? = null
    private var saved: String? = null
    private lateinit var body: LinearLayout

    override fun restore(state: Bundle?) { saved = state?.getString("day") }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("day", day)
    }

    override fun build() {
        id = intent.getStringExtra(LoginActivity.EXTRA_GOAL) ?: run { finish(); return }
        saved?.let { day = it }
        body = column()
        draw()
    }

    private fun goal(): Goal? = Vault.journal(this).goal(id)

    /** Rebuild everything below the band from the stored goal. */
    private fun draw() {
        val g = goal() ?: run { finish(); return }
        bandTitle.text = g.title
        bandSub.text = g.why.ifEmpty { "Wie nah bist du diesem Ziel? 0 = weit weg, 10 = erreicht." }
        body.removeAllViews()
        content = body

        section("Einschätzen")
        val existing = g.ratings.firstOrNull { it.day == day }
        value = existing?.value
        dayBar(body, { day }) { day = it; draw() }.text = Days.long(day) + if (day == Days.today()) " · Heute" else ""
        if (existing != null && Days.dayOf(existing.savedAt) > day) hint("Nachgetragen am ${Days.full(Days.dayOf(existing.savedAt))}")
        val note = slider()
        note.setText(existing?.note ?: "")
        button(if (existing == null) "Einschätzung speichern" else "Einschätzung ändern") {
            val v = value ?: run { note.error = "Bitte zuerst den Regler setzen"; return@button }
            val r = Rating(day, v, note.text.toString().trim(), System.currentTimeMillis())
            Vault.editJournal(this) { j -> j.withGoal(g.withRating(r).copy(savedAt = System.currentTimeMillis())) }
            draw()
        }

        section("Verlauf")
        if (g.ratings.isEmpty()) {
            hint("Noch keine Einschätzung.")
        } else {
            val today = Days.today()
            body.addView(Curve(this).apply {
                from = minOf(g.ratings.first().day, Days.plus(today, -13)); to = today
                points = g.series(); joinAll = true; selected = day
                contentDescription = "Verlauf ${g.title}"
                onPick = { d -> day = d; draw() }
            }, lp(top = 10, side = 12))
            for (r in g.ratings.sortedByDescending { it.day }) {
                val box = card(color = if (r.day == day) PALE else ROW1, onClick = { day = r.day; draw() })
                cardText("${Days.full(r.day)}: ${r.value}/10", box, bold = true)
                if (r.note.isNotBlank()) cardText(r.note, box, 14f)
            }
            existing?.let { r ->
                button("Einschätzung vom ${Days.full(r.day)} löschen", plain = true) {
                    AlertDialog.Builder(this).setMessage("Diese Einschätzung löschen?")
                        .setPositiveButton("Löschen") { _, _ ->
                            Vault.editJournal(this) { j -> j.withGoal(g.withoutRating(r.day).copy(savedAt = System.currentTimeMillis())) }
                            draw()
                        }
                        .setNegativeButton("Abbrechen", null).show()
                }
            }
        }

        section("Ziel")
        val title = field("Mein Ziel", g.title)
        val why = field("Warum ist es mir wichtig?", g.why, lines = 2)
        button("Text speichern", plain = true) {
            val t = title.text.toString().trim()
            if (t.isEmpty()) { title.error = "Bitte einen Namen"; return@button }
            Vault.editJournal(this) { j -> j.withGoal(g.copy(title = t, why = why.text.toString().trim(), savedAt = System.currentTimeMillis())) }
            draw()
        }
        if (g.closed.isEmpty()) {
            button("Erreicht oder abgelegt", plain = true) { setClosed(g, Days.today()) }
        } else {
            hint("Abgeschlossen am ${Days.full(g.closed)}.")
            button("Wieder aktiv", plain = true) { setClosed(g, "") }
        }
        button("Ziel löschen", plain = true) {
            AlertDialog.Builder(this).setTitle("Ziel löschen?")
                .setMessage("Das Ziel und alle Einschätzungen werden gelöscht. Tipp: „Erreicht oder abgelegt“ behält den Verlauf.")
                .setPositiveButton("Löschen") { _, _ -> Vault.editJournal(this) { it.withoutGoal(g.id) }; finish() }
                .setNegativeButton("Abbrechen", null).show()
        }
    }

    private fun setClosed(g: Goal, closed: String) {
        Vault.editJournal(this) { j -> j.withGoal(g.copy(closed = closed, savedAt = System.currentTimeMillis())) }
        draw()
    }

    /** 0..10 slider for [value] plus a note field. Returns the note field. */
    private fun slider(): EditText {
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(TextView(this).apply { text = "Wie nah bin ich?"; typeface = bold(); textSize = 16f; setTextColor(INK) },
            LinearLayout.LayoutParams(0, WRAP, 1f))
        val shown = TextView(this).apply { typeface = bold(); textSize = 20f; setTextColor(INK) }
        head.addView(shown)
        body.addView(head, lp(top = 18, side = 20))
        val bar = SeekBar(this).apply { max = 10; progressTintList = accentTint; thumbTintList = accentTint; contentDescription = "Wie nah bin ich, 0 bis 10" }
        fun show() {
            shown.text = value?.toString() ?: "–"
            bar.alpha = if (value == null) 0.35f else 1f
        }
        bar.progress = value ?: 5
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) { value = p; show() } }
            override fun onStartTrackingTouch(sb: SeekBar) { value = sb.progress; show() }
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        show()
        body.addView(bar, lp(top = 4, side = 8))
        val ends = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ends.addView(TextView(this).apply { text = "0 · weit weg"; textSize = 12f; setTextColor(GRAY) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        ends.addView(TextView(this).apply { text = "erreicht · 10"; textSize = 12f; setTextColor(GRAY) })
        body.addView(ends, lp(side = 20))
        return field("Was hat sich getan? (optional)", lines = 2)
    }
}
