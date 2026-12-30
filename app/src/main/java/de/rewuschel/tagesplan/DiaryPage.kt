package de.rewuschel.tagesplan

import android.os.Bundle
import java.util.Locale

/**
 * Tab "Tagebuch": today's check-in on top, one curve per scale over a chosen range,
 * and everything about one picked day (check-in, notes, goal ratings, reflection
 * answers, that day's plan from the archive). Any past day can be opened and filled in later.
 */
class DiaryPage(host: LoginActivity) : Page(host) {
    private var range = 30
    private var day = Days.today()

    override fun arrive(args: Bundle?) {
        args?.getString(LoginActivity.EXTRA_DAY)?.takeIf { it <= Days.today() }?.let { day = it }
    }

    override fun render() {
        val j = Vault.journal(act)
        val today = Days.today()
        if (day > today) day = today
        band("Tagebuch", "Wie es dir geht, Tag für Tag. Nur für dich, verschlüsselt auf dem Handy.")

        val c = j.checkIns[today]
        if (c == null) {
            button("Wie geht es dir heute?") { go(CheckInActivity::class.java) }
        } else {
            val box = card(onClick = { go(CheckInActivity::class.java) })
            cardText("Heute", box, 12f, GRAY)
            cardText(summary(c).ifEmpty { "Notiz eingetragen" }, box, bold = true)
            cardText("Antippen zum Ändern", box, 12f, GRAY)
        }
        Backups.nudge(act, j)?.let { hint(it) }

        section("Verlauf")
        segments(RANGES, range) { range = it; host.render() }
        val first = j.checkIns.keys.minOrNull() ?: today
        val from = if (range == 0) minOf(first, Days.plus(today, -13)) else Days.plus(today, -(range - 1))
        val shown = Journal.SCALES.filter { s -> s.key in j.scales || j.checkIns.values.any { s.key in it.values } }
        if (j.checkIns.isEmpty()) hint("Noch keine Einträge. Fang mit dem heutigen Tag an.")
        for (s in shown) {
            val pts = j.series(s.key, from, today)
            val avg = if (pts.isEmpty()) "keine Werte" else "Ø " + String.format(Locale.GERMANY, "%.1f", pts.map { it.second }.average())
            val sel = j.checkIns[day]?.values?.get(s.key)?.let { " · ${Days.short(day)}: $it" } ?: ""
            label("${s.label}  ·  $avg$sel")
            content.addView(Curve(act).apply {
                this.from = from; this.to = today; points = pts; selected = day
                contentDescription = "${s.label}, $avg"
                onPick = { d -> day = d; host.render() }
            }, lp(top = 6, side = 12))
        }

        section("Tag ansehen")
        dayBar(content, { day }) { day = it; host.render() }.text =
            Days.long(day) + if (day == today) " · Heute" else ""
        renderDay(j)
        button(if (j.checkIns[day] == null) "Für diesen Tag eintragen" else "Eintrag ändern", plain = true) {
            go(CheckInActivity::class.java, CheckInActivity.EXTRA_DAY to day)
        }
    }

    private fun summary(c: CheckIn) =
        Journal.SCALES.mapNotNull { s -> c.values[s.key]?.let { "${s.label} $it" } }.joinToString("  ·  ")

    private fun renderDay(j: Journal) {
        val c = j.checkIns[day]
        if (c == null) {
            hint("Kein Eintrag für diesen Tag.")
        } else {
            summary(c).takeIf { it.isNotEmpty() }?.let { label(it) }
            if (c.note.isNotBlank()) label(c.note, bold = false)
            if (Days.dayOf(c.savedAt) > day) hint("Nachgetragen am ${Days.full(Days.dayOf(c.savedAt))}")
        }

        val written = j.notes.filter { it.day == day }
        val discussed = j.notes.filter { it.done == day }
        if (written.isNotEmpty() || discussed.isNotEmpty()) {
            label("Notizen")
            for (n in written) hint("• ${NotesPage.targetName(n.target)}: ${n.text}")
            for (n in discussed) hint("✓ besprochen (${NotesPage.targetName(n.target)}): ${n.text}")
        }

        val rated = j.goals.mapNotNull { g -> g.ratings.firstOrNull { it.day == day }?.let { g to it } }
        if (rated.isNotEmpty()) {
            label("Ziele")
            for ((g, r) in rated) hint("${g.title}: ${r.value}/10" + if (r.note.isNotBlank()) " · ${r.note}" else "")
        }

        j.reflections[day]?.let { r ->
            label("Reflexion")
            for (q in Reflection.QUESTIONS) r.answers[q.key]?.let { hint("${q.title}: $it") }
        }

        val plan = Vault.archive(act)[day]
            ?: Plan.decode(Store.planJson(act)).filter { it.date == day }.takeIf { it.isNotEmpty() }
        label("Plan")
        if (plan.isNullOrEmpty()) {
            hint("Für diesen Tag ist kein Plan gespeichert.")
        } else {
            for (e in plan.sortedBy { it.start }) {
                val time = if (e.start.isEmpty()) "" else e.start + (if (e.end.isNotEmpty()) "–${e.end}" else "") + "  "
                hint(time + e.title + if (e.place.isNotBlank()) " · ${e.place}" else "")
            }
        }
    }

    companion object {
        /** Days shown, 0 = everything. */
        private val RANGES = listOf(14 to "14 Tage", 30 to "30 Tage", 90 to "90 Tage", 0 to "Alles")
    }
}
