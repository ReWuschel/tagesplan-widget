package de.rewuschel.tagesplan

import android.app.AlertDialog
import android.widget.LinearLayout
import java.util.UUID

/**
 * Tab "Ziele": therapy goals with a self-rating curve each (0 = far away, 10 =
 * reached). Tap a goal to rate it, see its history, rename, close or delete it.
 */
class GoalsPage(host: LoginActivity) : Page(host) {
    private var showClosed = false

    override fun render() {
        val j = Vault.journal(act)
        band("Ziele", "Deine Therapieziele. Schätze ab und zu ein, wie nah du ihnen bist: 0 = weit weg, 10 = erreicht.")
        button("Neues Ziel") { newGoal() }

        val active = j.goals.filter { it.closed.isEmpty() }
        if (active.isEmpty()) {
            hint("Noch keine Ziele. Ziele aus der Therapie, z. B. „Wieder durchschlafen“ oder „Grenzen setzen“.")
        }
        for (g in active) goalCard(g)

        val closed = j.goals.filter { it.closed.isNotEmpty() }.sortedByDescending { it.closed }
        if (closed.isNotEmpty()) {
            section("Abgeschlossen (${closed.size})")
            if (showClosed) {
                for (g in closed) goalCard(g)
                button("Weniger zeigen", plain = true) { showClosed = false; host.render() }
            } else {
                button("Anzeigen", plain = true) { showClosed = true; host.render() }
            }
        }
    }

    private fun goalCard(g: Goal) {
        val box = card(color = if (g.closed.isEmpty()) ROW1 else ROW2, onClick = { open(g) })
        cardText(g.title, box, 16f, bold = true)
        val last = g.latest()
        val today = Days.today()
        val line = when {
            g.closed.isNotEmpty() -> "Abgeschlossen ${Days.full(g.closed)}" + (last?.let { " · zuletzt ${it.value}/10" } ?: "")
            last == null -> "Noch nicht eingeschätzt · antippen"
            else -> "Zuletzt ${last.value}/10 am ${Days.full(last.day)}"
        }
        cardText(line, box, 13f, GRAY)
        if (g.ratings.size >= 2) {
            val from = minOf(g.ratings.first().day, Days.plus(today, -13))
            box.addView(Curve(act).apply {
                this.from = from; this.to = if (g.closed.isNotEmpty()) maxOf(g.closed, g.ratings.last().day) else today
                points = g.series(); joinAll = true; heightDp = 90; isClickable = false; isEnabled = false
                contentDescription = "Verlauf ${g.title}"
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        }
        if (g.closed.isEmpty() && last != null && Curve.daysBetween(last.day, today) >= 7) {
            cardText("Länger nicht eingeschätzt – wie nah bist du jetzt?", box, 13f, 0xFF8A6500.toInt(), bold = true)
        }
    }

    private fun open(g: Goal) = go(GoalActivity::class.java, LoginActivity.EXTRA_GOAL to g.id)

    private fun newGoal() {
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), 0) }
        val title = field("Mein Ziel", parent = box)
        val why = field("Warum ist es mir wichtig? (optional)", lines = 2, parent = box)
        AlertDialog.Builder(act).setTitle("Neues Ziel").setView(box)
            .setPositiveButton("Anlegen") { _, _ ->
                val t = title.text.toString().trim()
                if (t.isEmpty()) return@setPositiveButton
                val g = Goal(UUID.randomUUID().toString(), t, why.text.toString().trim(), Days.today(), "", emptyList(),
                    System.currentTimeMillis())
                Vault.editJournal(act) { it.withGoal(g) }
                host.render()
                open(g)
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }
}
