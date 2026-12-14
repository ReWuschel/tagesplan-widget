package de.rewuschel.tagesplan

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Days {
    private fun fmt(p: String) = SimpleDateFormat(p, Locale.GERMANY)

    fun today(): String = fmt("yyyy-MM-dd").format(Date())
    fun nowTime(): String = fmt("HH:mm").format(Date())
    fun clock(millis: Long): String = fmt("HH:mm").format(Date(millis))

    private fun parse(day: String): Date? = runCatching { fmt("yyyy-MM-dd").parse(day) }.getOrNull()

    /** "Heute", "Morgen" or "Mittwoch". */
    fun relative(day: String): String {
        val d = parse(day) ?: return day
        val cal = Calendar.getInstance().apply { time = Date(); add(Calendar.DAY_OF_YEAR, 1) }
        return when (day) {
            today() -> "Heute"
            fmt("yyyy-MM-dd").format(cal.time) -> "Morgen"
            else -> fmt("EEEE").format(d)
        }
    }

    /** "Montag, 30.11." */
    fun long(day: String): String = parse(day)?.let { fmt("EEEE, dd.MM.").format(it) } ?: day

    /** "Mo. 30.11." */
    fun short(day: String): String = parse(day)?.let { fmt("EE dd.MM.").format(it) } ?: day

    /** Epoch millis of HH:mm on yyyy-MM-dd, or null. */
    fun at(day: String, time: String): Long? =
        runCatching { fmt("yyyy-MM-dd HH:mm").parse("$day $time")!!.time }.getOrNull()

    /** yyyy-MM-dd shifted by [days]. */
    fun plus(day: String, days: Int): String {
        val d = parse(day) ?: return day
        val cal = Calendar.getInstance().apply { time = d; add(Calendar.DAY_OF_YEAR, days) }
        return fmt("yyyy-MM-dd").format(cal.time)
    }

    /** "14.12.2026" */
    fun full(day: String): String = parse(day)?.let { fmt("dd.MM.yyyy").format(it) } ?: day

    /** yyyy-MM-dd of an epoch millis timestamp. */
    fun dayOf(millis: Long): String = fmt("yyyy-MM-dd").format(Date(millis))

    fun nextMidnight(): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 5); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
