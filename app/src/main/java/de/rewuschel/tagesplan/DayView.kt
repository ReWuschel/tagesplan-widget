package de.rewuschel.tagesplan

import android.content.Context

enum class RowState { DONE, NOW, NEXT, LATER }

/** The day the widget and app show, with entry types the user hid filtered out. */
data class DayView(val day: String, val entries: List<Entry>, val hiddenCount: Int) {

    /** Entries without a start time are notes for the day: never done, never highlighted. */
    private fun timeless(e: Entry) = e.start.isEmpty()
    private fun done(e: Entry, now: String) = !timeless(e) && e.end.ifEmpty { e.start } <= now && !(e.end.isEmpty() && e.start == now)
    private fun running(e: Entry, now: String) = e.end.isNotEmpty() && e.start <= now && now < e.end

    fun state(i: Int, now: String = Days.nowTime()): RowState {
        val today = Days.today()
        if (day > today) return if (i == 0) RowState.NEXT else RowState.LATER
        if (day < today) return RowState.DONE
        val e = entries[i]
        if (timeless(e)) return RowState.LATER
        if (running(e, now)) return RowState.NOW
        if (done(e, now)) return RowState.DONE
        val anyRunning = entries.any { running(it, now) }
        val firstOpen = entries.indexOfFirst { !timeless(it) && !done(it, now) }
        return if (!anyRunning && i == firstOpen) RowState.NEXT else RowState.LATER
    }

    /**
     * Next moment the widget must re-render: any start or end still ahead, one
     * minute after the start of entries without an end (they turn done then),
     * and midnight at the latest (title, "Heute"/"Morgen" label, day switch).
     */
    fun nextBoundary(): Long {
        val nowMs = System.currentTimeMillis()
        val times = entries.flatMap { e ->
            val start = Days.at(day, e.start)
            listOfNotNull(start, Days.at(day, e.end), if (e.end.isEmpty() && start != null) start + 60_000 else null)
        }
        return (times.filter { it > nowMs } + Days.nextMidnight()).min()
    }

    companion object {
        fun load(ctx: Context): DayView {
            val hidden = Store.hidden(ctx)
            val all = Plan.decode(Store.planJson(ctx))
            val visible = all.filter { it.title !in hidden }
            val day = pickDay(visible)
            val dayAll = all.filter { it.date == day }
            val list = visible.filter { it.date == day }.sortedBy { it.start }
            return DayView(day, list, dayAll.size - list.size)
        }

        /** Today while something is left; afterwards the next day with a plan. */
        fun pickDay(entries: List<Entry>): String {
            val today = Days.today()
            val now = Days.nowTime()
            val todayLeft = entries.any { it.date == today && it.end.ifEmpty { it.start } > now }
            val later = entries.filter { it.date > today }.minOfOrNull { it.date }
            return if (todayLeft || later == null) today else later
        }
    }
}
