package de.rewuschel.tagesplan

import android.os.Bundle
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * Daily check-in: a few 0..10 scales and a free note. Any past day can be filled
 * in later. Changes save on their own when the day changes or the screen closes.
 */
class CheckInActivity : Screen() {
    private var day = Days.today()
    private val values = mutableMapOf<String, Int>()
    private var loaded: CheckIn? = null
    private lateinit var dayTitle: TextView
    private lateinit var late: TextView
    private lateinit var scalesBox: LinearLayout
    private lateinit var note: EditText

    private var saved: String? = null

    override fun restore(state: Bundle?) { saved = state?.getString("day") }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("day", day)
    }

    override fun build() {
        day = (saved ?: intent.getStringExtra(EXTRA_DAY))?.takeIf { it <= Days.today() } ?: Days.today()
        bandTitle.text = "Wie geht es dir?"
        bandSub.text = "Kurz einschätzen, 0 bis 10. Nur für dich, verschlüsselt auf dem Handy."

        dayTitle = dayBar(content, { day }) { switchTo(it) }
        late = hint("")
        scalesBox = column()
        label("Notiz zum Tag")
        note = field("Was war heute wichtig?", lines = 4)
        button("Fertig") { save(); finish() }
        button("Verlauf ansehen", plain = true) { save(); go(this, HistoryActivity::class.java, EXTRA_DAY to day) }

        section("Skalen")
        hint("Welche Skalen willst du täglich einschätzen?")
        val chosen = Vault.journal(this).scales
        for (s in Journal.SCALES) {
            content.addView(CheckBox(this).apply {
                text = s.label; textSize = 15f; setTextColor(INK); buttonTintList = accentTint
                setPadding(dp(12), dp(14), 0, dp(14)); isChecked = s.key in chosen
                setOnCheckedChangeListener { _, on ->
                    Vault.editJournal(this@CheckInActivity) { j ->
                        val keys = if (on) j.scales + s.key else j.scales - s.key
                        j.copy(scales = Journal.SCALES.map { it.key }.filter { it in keys })
                    }
                    renderScales()
                }
            }, lp(side = 8))
        }
        load()
    }

    private fun switchTo(d: String) {
        save()
        day = d
        load()
    }

    private fun load() {
        val c = Vault.journal(this).checkIns[day]
        loaded = c
        values.clear()
        c?.values?.let { values.putAll(it) }
        note.setText(c?.note ?: "")
        dayTitle.text = Days.long(day) + if (day == Days.today()) " · Heute" else ""
        late.text = when {
            c == null && day < Days.today() -> "Nachtrag: du trägst für einen vergangenen Tag ein."
            c != null && Days.dayOf(c.savedAt) > day -> "Nachgetragen am ${Days.full(Days.dayOf(c.savedAt))}"
            else -> ""
        }
        late.visibility = if (late.text.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        renderScales()
    }

    private fun renderScales() {
        scalesBox.removeAllViews()
        val keys = Vault.journal(this).scales
        // A scale rated on this day stays visible even if it was turned off later.
        val show = Journal.SCALES.filter { it.key in keys || it.key in values }
        if (show.isEmpty()) hint("Keine Skala gewählt. Wähle unten mindestens eine.", scalesBox)
        for (s in show) addScale(s)
        hint("Tippe auf die Zahl, um eine Einschätzung zu löschen.", scalesBox)
    }

    private fun addScale(s: Scale) {
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(TextView(this).apply {
            text = s.label; typeface = bold(); textSize = 16f; setTextColor(INK)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val value = TextView(this).apply {
            typeface = bold(); textSize = 20f; setTextColor(INK); setPadding(dp(16), 0, 0, 0)
            contentDescription = "${s.label} löschen"
        }
        head.addView(value)
        scalesBox.addView(head, lp(top = 18, side = 20))

        val bar = SeekBar(this).apply {
            max = 10; progressTintList = accentTint; thumbTintList = accentTint
            contentDescription = s.label
        }
        fun show() {
            val v = values[s.key]
            value.text = v?.toString() ?: "–"
            bar.alpha = if (v == null) 0.35f else 1f
            if (v != null) bar.progress = v
        }
        if (values[s.key] == null) bar.progress = 5
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) { values[s.key] = p; show() }
            }
            override fun onStartTrackingTouch(sb: SeekBar) { values[s.key] = sb.progress; show() }
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        value.setOnClickListener { values.remove(s.key); bar.progress = 5; show() }
        show()
        scalesBox.addView(bar, lp(top = 4, side = 8))

        val ends = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ends.addView(TextView(this).apply { text = "0 · ${s.low}"; textSize = 12f; setTextColor(GRAY) },
            LinearLayout.LayoutParams(0, WRAP, 1f))
        ends.addView(TextView(this).apply { text = "${s.high} · 10"; textSize = 12f; setTextColor(GRAY) })
        scalesBox.addView(ends, lp(side = 20))
    }

    /** Write the shown day if anything differs from what was loaded. */
    private fun save() {
        val text = note.text.toString().trim()
        val old = loaded
        if (old == null && values.isEmpty() && text.isEmpty()) return
        if (old != null && old.values == values && old.note == text) return
        val c = CheckIn(day, values.toMap(), text, System.currentTimeMillis())
        Vault.editJournal(this) { it.withCheckIn(c) }
        loaded = c
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    companion object {
        const val EXTRA_DAY = "day"
    }
}
