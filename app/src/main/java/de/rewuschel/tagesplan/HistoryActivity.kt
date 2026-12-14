package de.rewuschel.tagesplan

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import java.util.Locale

/**
 * History: one curve per scale over a chosen range, and below it everything about
 * one day (check-in, notes, that day's plan from the archive). Any past day can be
 * opened and filled in later.
 */
class HistoryActivity : Screen() {
    private var range = 30
    private var day = Days.today()
    private lateinit var curves: LinearLayout
    private lateinit var dayTitle: TextView
    private lateinit var dayBox: LinearLayout

    private var saved: String? = null

    override fun restore(state: Bundle?) { saved = state?.getString("day") }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("day", day)
    }

    override fun build() {
        day = saved ?: intent.getStringExtra(CheckInActivity.EXTRA_DAY) ?: Days.today()
        bandTitle.text = "Verlauf"
        bandSub.text = "Tippe in eine Kurve, um den Tag zu öffnen."

        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        RANGES.forEachIndexed { i, (days, name) ->
            val b = RadioButton(this).apply {
                id = android.view.View.generateViewId(); text = name; tag = days; buttonDrawable = null
                gravity = android.view.Gravity.CENTER; setBackgroundResource(R.drawable.seg); setTextColor(INK)
                typeface = bold(); textSize = 14f
            }
            group.addView(b, RadioGroup.LayoutParams(0, dp(44), 1f).apply { if (i > 0) marginStart = dp(6) })
            if (days == range) b.isChecked = true
        }
        group.setOnCheckedChangeListener { g, id -> range = g.findViewById<android.view.View>(id).tag as Int; renderCurves() }
        content.addView(group, lp(top = 16, side = 16))

        curves = column()
        dayTitle = dayBar(content, { day }) { day = it; renderCurves(); renderDay() }
        dayBox = column()
        button("Für diesen Tag eintragen") { go(this, CheckInActivity::class.java, CheckInActivity.EXTRA_DAY to day) }
        button("Notizen", plain = true) { go(this, NotesActivity::class.java) }
    }

    override fun onResume() {
        super.onResume()
        renderCurves()
        renderDay()
    }

    private fun renderCurves() {
        val j = Vault.journal(this)
        val to = Days.today()
        val first = j.checkIns.keys.minOrNull() ?: to
        val from = if (range == 0) minOf(first, Days.plus(to, -13)) else Days.plus(to, -(range - 1))
        curves.removeAllViews()
        val shown = Journal.SCALES.filter { s -> s.key in j.scales || j.checkIns.values.any { s.key in it.values } }
        if (j.checkIns.isEmpty()) hint("Noch keine Einträge. Fang mit dem heutigen Tag an.", curves)
        for (s in shown) {
            val pts = j.series(s.key, from, to)
            val avg = if (pts.isEmpty()) "keine Werte" else "Ø " + String.format(Locale.GERMANY, "%.1f", pts.map { it.second }.average())
            val sel = j.checkIns[day]?.values?.get(s.key)?.let { " · ${Days.short(day)}: $it" } ?: ""
            label("${s.label}  ·  $avg$sel", curves)
            curves.addView(Curve(this).apply {
                this.from = from; this.to = to; points = pts; selected = day
                contentDescription = "${s.label}, $avg"
                onPick = { d -> day = d; renderCurves(); renderDay() }
            }, lp(top = 6, side = 12))
        }
    }

    private fun renderDay() {
        dayTitle.text = Days.long(day) + if (day == Days.today()) " · Heute" else ""
        dayBox.removeAllViews()
        val j = Vault.journal(this)
        val c = j.checkIns[day]
        if (c == null) {
            hint("Kein Eintrag für diesen Tag.", dayBox)
        } else {
            val vals = Journal.SCALES.mapNotNull { s -> c.values[s.key]?.let { "${s.label} $it" } }.joinToString("  ·  ")
            if (vals.isNotEmpty()) label(vals, dayBox, bold = true)
            if (c.note.isNotBlank()) label(c.note, dayBox, bold = false)
            if (Days.dayOf(c.savedAt) > day) hint("Nachgetragen am ${Days.full(Days.dayOf(c.savedAt))}", dayBox)
        }

        val written = j.notes.filter { it.day == day }
        val discussed = j.notes.filter { it.done == day }
        if (written.isNotEmpty() || discussed.isNotEmpty()) {
            label("Notizen", dayBox)
            for (n in written) hint("• ${NotesActivity.targetName(n.target)}: ${n.text}", dayBox)
            for (n in discussed) hint("✓ besprochen (${NotesActivity.targetName(n.target)}): ${n.text}", dayBox)
        }

        val plan = Vault.archive(this)[day]
            ?: Plan.decode(Store.planJson(this)).filter { it.date == day }.takeIf { it.isNotEmpty() }
        label("Plan", dayBox)
        if (plan.isNullOrEmpty()) {
            hint("Für diesen Tag ist kein Plan gespeichert.", dayBox)
        } else {
            for (e in plan.sortedBy { it.start }) {
                val time = if (e.start.isEmpty()) "" else e.start + (if (e.end.isNotEmpty()) "–${e.end}" else "") + "  "
                hint(time + e.title + if (e.place.isNotBlank()) " · ${e.place}" else "", dayBox)
            }
        }
    }

    companion object {
        /** Days shown, 0 = everything. */
        private val RANGES = listOf(14 to "14 Tage", 30 to "30 Tage", 90 to "90 Tage", 0 to "Alles")
    }
}
