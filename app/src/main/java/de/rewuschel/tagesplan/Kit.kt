package de.rewuschel.tagesplan

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
const val INK = 0xFF111827.toInt()
const val GRAY = 0xFF6B7280.toInt()
const val YELLOW = 0xFFFFCC00.toInt()
const val PALE = 0xFFFFF4C2.toInt()
const val ROW1 = 0xFFF9FAFB.toInt()
const val ROW2 = 0xFFF3F4F6.toInt()
const val LINE = 0xFFE5E7EB.toInt()

/**
 * View building blocks in the app's portal look (Nunito, yellow bands, grey
 * section bars). Shared by the full-screen journal activities and the tab pages.
 * Every block adds itself to [content] unless a parent is given.
 */
interface Kit {
    val act: Activity
    var content: LinearLayout

    fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()
    fun bold(): Typeface = act.resources.getFont(R.font.nunito_800)
    val accentTint: ColorStateList get() = ColorStateList.valueOf(0xFFE0B400.toInt())

    fun lp(w: Int = MATCH, h: Int = WRAP, top: Int = 0, side: Int = 0) = LinearLayout.LayoutParams(w, h).apply {
        topMargin = dp(top); marginStart = dp(side); marginEnd = dp(side)
    }

    /** Yellow band with a title and a sub line, as at the top of each page. */
    fun band(title: String, sub: String, parent: ViewGroup = content): LinearLayout {
        val b = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(YELLOW); setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        b.addView(TextView(act).apply { text = title; typeface = bold(); textSize = 20f; setTextColor(INK) })
        if (sub.isNotEmpty()) b.addView(TextView(act).apply { text = sub; textSize = 15f; setTextColor(INK); setPadding(0, dp(2), 0, 0) })
        parent.addView(b, lp())
        return b
    }

    fun section(title: String, parent: ViewGroup = content): TextView = TextView(act).apply {
        text = title; isAllCaps = true; typeface = bold(); textSize = 15f
        setTextColor(INK); setBackgroundColor(LINE); setPadding(dp(20), dp(14), dp(20), dp(14))
    }.also { parent.addView(it, lp(top = 24)) }

    fun hint(text: String, parent: ViewGroup = content): TextView = TextView(act).apply {
        this.text = text; textSize = 13f; setTextColor(GRAY); setPadding(dp(20), dp(10), dp(20), 0)
    }.also { parent.addView(it) }

    fun label(text: String, parent: ViewGroup = content, size: Float = 15f, bold: Boolean = true): TextView = TextView(act).apply {
        this.text = text; textSize = size; setTextColor(INK)
        if (bold) typeface = bold()
        setPadding(dp(20), dp(14), dp(20), 0)
    }.also { parent.addView(it) }

    fun button(text: String, plain: Boolean = false, parent: ViewGroup = content, onClick: () -> Unit): Button =
        Button(act).apply {
            this.text = text
            setBackgroundResource(if (plain) R.drawable.btn_plain else R.drawable.btn_yellow)
            typeface = bold(); isAllCaps = true; letterSpacing = 0.04f
            setTextColor(INK); textSize = 14f; stateListAnimator = null
            setOnClickListener { onClick() }
        }.also { parent.addView(it, lp(h = dp(52), top = 10, side = 16)) }

    fun field(
        hint: String, value: String = "", lines: Int = 1, parent: ViewGroup = content,
        type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
    ): EditText = EditText(act).apply {
        this.hint = hint; setText(value); setBackgroundResource(R.drawable.field)
        setPadding(dp(14), dp(12), dp(14), dp(12)); setTextColor(INK); setHintTextColor(0xFF9CA3AF.toInt()); textSize = 16f
        if (lines > 1) {
            inputType = type or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = lines; gravity = Gravity.TOP or Gravity.START
        } else {
            inputType = type
        }
    }.also { parent.addView(it, lp(top = 10, side = 16)) }

    fun column(parent: ViewGroup = content): LinearLayout =
        LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }.also { parent.addView(it, lp()) }

    /** Tappable box with a pale or grey background, inset from the edges. */
    fun card(parent: ViewGroup = content, color: Int = PALE, onClick: (() -> Unit)? = null): LinearLayout =
        LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(color); setPadding(dp(14), dp(10), dp(14), dp(12))
            if (onClick != null) setOnClickListener { onClick() }
        }.also { parent.addView(it, lp(top = 8, side = 16)) }

    fun cardText(text: String, parent: ViewGroup, size: Float = 15f, color: Int = INK, bold: Boolean = false): TextView =
        TextView(act).apply {
            this.text = text; textSize = size; setTextColor(color); if (bold) typeface = bold()
        }.also { parent.addView(it) }

    /** Row of equal segmented buttons; exactly one is checked. */
    fun <T> segments(options: List<Pair<T, String>>, selected: T, parent: ViewGroup = content, onPick: (T) -> Unit) {
        val group = android.widget.RadioGroup(act).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
        options.forEachIndexed { i, (value, name) ->
            val b = android.widget.RadioButton(act).apply {
                id = android.view.View.generateViewId(); text = name; buttonDrawable = null
                gravity = Gravity.CENTER; setBackgroundResource(R.drawable.seg); setTextColor(INK)
                typeface = bold(); textSize = 14f; isChecked = value == selected
                setOnClickListener { if (value != selected) onPick(value) }
            }
            group.addView(b, android.widget.RadioGroup.LayoutParams(0, dp(44), 1f).apply { if (i > 0) marginStart = dp(6) })
        }
        parent.addView(group, lp(top = 12, side = 16))
    }

    /** Day bar "‹  Montag, 14.12.  ›" with a date picker on tap. Never past today. */
    fun dayBar(parent: ViewGroup, day: () -> String, onChange: (String) -> Unit): TextView {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(YELLOW)
        }
        val title = TextView(act).apply {
            typeface = bold(); textSize = 17f; setTextColor(INK); gravity = Gravity.CENTER
            setOnClickListener { pickDay(day()) { onChange(it) } }
        }
        fun arrow(text: String, step: Int, desc: String) = TextView(act).apply {
            this.text = text; textSize = 26f; setTextColor(INK); gravity = Gravity.CENTER; contentDescription = desc
            setOnClickListener {
                val d = Days.plus(day(), step)
                if (d <= Days.today()) onChange(d)
            }
        }
        row.addView(arrow("‹", -1, "Tag davor"), LinearLayout.LayoutParams(dp(52), dp(52)))
        row.addView(title, LinearLayout.LayoutParams(0, dp(52), 1f))
        row.addView(arrow("›", 1, "Tag danach"), LinearLayout.LayoutParams(dp(52), dp(52)))
        parent.addView(row, lp(top = 16, side = 16))
        return title
    }

    /** Date picker. [min] and [max] are yyyy-MM-dd, "" for no limit; by default no future days. */
    fun pickDay(current: String, min: String = "", max: String = Days.today(), onPick: (String) -> Unit) {
        val cal = Calendar.getInstance()
        runCatching { cal.time = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).parse(current)!! }
        DatePickerDialog(act, { _, y, m, d ->
            onPick(String.format(Locale.ROOT, "%04d-%02d-%02d", y, m + 1, d))
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            // Noon keeps the limit on the right day across daylight saving changes.
            if (min.isNotEmpty()) Days.at(min, "12:00")?.let { datePicker.minDate = it }
            if (max.isNotEmpty()) Days.at(max, "12:00")?.let { datePicker.maxDate = it }
        }.show()
    }

    fun go(cls: Class<out Activity>, vararg extras: Pair<String, String>) =
        act.startActivity(Intent(act, cls).apply { extras.forEach { (k, v) -> putExtra(k, v) } })
}
