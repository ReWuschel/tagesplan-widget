package de.rewuschel.tagesplan

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View

/**
 * One 0..10 scale over a range of days: 2dp line between consecutive days (a gap
 * where a day is missing), a dot per rated day, hairline grid at 0/5/10.
 * Tapping picks the nearest day; the picked day gets a guide line and a ring.
 */
class Curve(ctx: Context) : View(ctx) {
    var from = Days.today()
    var to = Days.today()
    var points: List<Pair<String, Int>> = emptyList()
    var selected: String? = null
    var onPick: (String) -> Unit = {}
    var heightDp = 130
    /** Connect every point (sparse ratings) instead of only consecutive days (daily check-ins). */
    var joinAll = false

    private val d = resources.displayMetrics.density
    private val ink = 0xFF8A6500.toInt()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink; strokeWidth = 2 * d; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val grid = Paint().apply { color = 0xFFE5E7EB.toInt(); strokeWidth = 1f }
    private val guide = Paint().apply { color = 0xFF9CA3AF.toInt(); strokeWidth = 1f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6B7280.toInt(); textSize = 11 * d }

    private val left = 22 * d
    private val right = 14 * d
    private val top = 8 * d
    private val bottom = 20 * d

    init {
        contentDescription = "Verlauf"
        isClickable = true
    }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), (heightDp * d).toInt())

    private fun span() = maxOf(1, daysBetween(from, to))
    private fun x(day: String) = left + (width - left - right) * daysBetween(from, day) / span().toFloat()
    private fun y(v: Int) = top + (height - top - bottom) * (10 - v) / 10f

    override fun onDraw(c: Canvas) {
        for (v in listOf(0, 5, 10)) {
            c.drawLine(left, y(v), width - right, y(v), grid)
            c.drawText(v.toString(), 2 * d, y(v) + 4 * d, text)
        }
        c.drawText(Days.short(from), left, height - 4 * d, text)
        val end = Days.short(to)
        c.drawText(end, width - right - text.measureText(end), height - 4 * d, text)

        selected?.takeIf { it in from..to }?.let { c.drawLine(x(it), top, x(it), height - bottom, guide) }

        val path = Path()
        var prev: String? = null
        for ((day, v) in points) {
            if (prev != null && (joinAll || Days.plus(prev, 1) == day)) path.lineTo(x(day), y(v)) else path.moveTo(x(day), y(v))
            prev = day
        }
        c.drawPath(path, line)
        // Long ranges get smaller dots so they don't merge into a bar.
        val r = if (span() > 60) 2.5f * d else 4 * d
        for ((day, v) in points) {
            if (day == selected) {
                c.drawCircle(x(day), y(v), r + 4 * d, dot)
                c.drawCircle(x(day), y(v), r + 2 * d, ring)
            }
            c.drawCircle(x(day), y(v), r, dot)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (e.action != MotionEvent.ACTION_UP) return true
        val frac = ((e.x - left) / (width - left - right)).coerceIn(0f, 1f)
        val day = Days.plus(from, Math.round(frac * span()))
        // Snap to the nearest rated day when one is close, else take the tapped day.
        val near = points.minByOrNull { kotlin.math.abs(daysBetween(it.first, day)) }?.first
        val pick = if (near != null && kotlin.math.abs(daysBetween(near, day)) <= maxOf(1, span() / 30)) near else day
        if (pick <= Days.today()) onPick(pick)
        performClick()
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    companion object {
        /** Whole days from [a] to [b] (yyyy-MM-dd). */
        fun daysBetween(a: String, b: String): Int {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            val ta = runCatching { f.parse(a)!!.time }.getOrNull() ?: return 0
            val tb = runCatching { f.parse(b)!!.time }.getOrNull() ?: return 0
            return ((tb - ta) / 86_400_000L).toInt()
        }
    }
}
