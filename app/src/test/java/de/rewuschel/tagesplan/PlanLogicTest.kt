package de.rewuschel.tagesplan

import org.junit.Assert.assertEquals
import org.junit.Test

class PlanLogicTest {
    private fun e(date: String, start: String, end: String, title: String = "T$start") = Entry(date, start, end, title, "", "")

    @Test
    fun mergeKeepsOtherDaysAndReplacesFetchedDay() {
        val old = listOf(e("2026-11-29", "08:00", "09:00"), e("2026-11-30", "08:00", "09:00"), e("2026-11-30", "10:00", "11:00"))
        val fresh = listOf(e("2026-12-01", "09:00", "10:00"))
        val merged = Plan.merge(old, fresh, "2026-11-30")
        assertEquals(listOf("2026-11-30", "2026-11-30", "2026-12-01"), merged.map { it.date })
    }

    @Test
    fun diffFindsNewAndChangedDays() {
        val old = listOf(e("2026-11-30", "08:00", "09:00"))
        assertEquals(false, Plan.diff(old, old, "2026-11-30").any())
        val tomorrow = e("2026-12-01", "08:00", "09:00")
        assertEquals(listOf("2026-12-01"), Plan.diff(old, Plan.merge(old, listOf(tomorrow), "2026-11-30"), "2026-11-30").newDays)
        val moved = e("2026-11-30", "08:30", "09:00")
        val c = Plan.diff(old, Plan.merge(old, listOf(moved), "2026-11-30"), "2026-11-30")
        assertEquals(listOf("2026-11-30"), c.changedDays)
        assertEquals(listOf(moved), c.added)
        assertEquals(old, c.removed)
    }

    @Test
    fun cancelledDayAndDroppedRowCountAsChange() {
        val a = e("2026-11-30", "08:00", "09:00", "A")
        val b = e("2026-11-30", "10:00", "11:00", "B")
        val old = listOf(a, b)
        // Every appointment of today cancelled: empty plan page.
        val cleared = Plan.diff(old, Plan.merge(old, emptyList(), "2026-11-30", todayEmpty = true), "2026-11-30")
        assertEquals(listOf("2026-11-30"), cleared.changedDays)
        assertEquals(old, cleared.removed)
        // One row dropped.
        val dropped = Plan.diff(old, Plan.merge(old, listOf(a), "2026-11-30", todayEmpty = true), "2026-11-30")
        assertEquals(listOf(b), dropped.removed)
        // Past days never count.
        assertEquals(false, Plan.diff(listOf(e("2026-11-29", "08:00", "09:00")), emptyList(), "2026-11-30").any())
    }

    @Test
    fun rowStatesMoveWithTime() {
        val today = Days.today()
        val v = DayView(today, listOf(e(today, "08:00", "09:00"), e(today, "10:00", "11:00"), e(today, "12:00", "")), 0)
        assertEquals(listOf(RowState.NOW, RowState.LATER, RowState.LATER), (0..2).map { v.state(it, "08:30") })
        assertEquals(listOf(RowState.DONE, RowState.NEXT, RowState.LATER), (0..2).map { v.state(it, "09:00") })
        assertEquals(listOf(RowState.DONE, RowState.DONE, RowState.NEXT), (0..2).map { v.state(it, "11:30") })
        assertEquals(listOf(RowState.DONE, RowState.DONE, RowState.DONE), (0..2).map { v.state(it, "12:01") })
    }

    @Test
    fun emptyAnswerClearsTodayOnly() {
        val old = listOf(e("2026-11-30", "08:00", "09:00"), e("2026-12-01", "08:00", "09:00"))
        assertEquals(listOf("2026-12-01"), Plan.merge(old, emptyList(), "2026-11-30", todayEmpty = true).map { it.date })
        assertEquals(2, Plan.merge(old, emptyList(), "2026-11-30").size)
        // A fetch that returns tomorrow must not wipe the rest of today.
        assertEquals(3, Plan.merge(old, listOf(e("2026-12-01", "09:00", "10:00"), e("2026-12-01", "08:00", "09:00")), "2026-11-30", todayEmpty = true).size)
    }

    @Test
    fun diffIgnoresHiddenTypesAndOrder() {
        val a = e("2026-11-30", "08:00", "09:00", "A")
        val b = e("2026-11-30", "08:00", "09:00", "B")
        val noise = e("2026-11-30", "12:00", "13:00", "Essen")
        val moved = noise.copy(place = "Raum 2")
        val none = PlanChange(emptyList(), emptyList())
        assertEquals(none, Plan.diff(listOf(a, b), listOf(b, a), "2026-11-30").let { PlanChange(it.newDays, it.changedDays) })
        assertEquals(none, Plan.diff(listOf(a, noise), listOf(a, moved), "2026-11-30", setOf("Essen")).let { PlanChange(it.newDays, it.changedDays) })
        assertEquals(PlanChange(emptyList(), listOf("2026-11-30")), Plan.diff(listOf(a, noise), listOf(a, moved), "2026-11-30").let { PlanChange(it.newDays, it.changedDays) })
    }

    @Test
    fun timelessEntriesAreNeverDoneOrHighlighted() {
        val today = Days.today()
        val v = DayView(today, listOf(e(today, "", "", "Hinweis"), e(today, "10:00", "11:00")), 0)
        assertEquals(listOf(RowState.LATER, RowState.NEXT), (0..1).map { v.state(it, "09:00") })
        assertEquals(listOf(RowState.LATER, RowState.DONE), (0..1).map { v.state(it, "12:00") })
    }

    @Test
    fun nextBoundaryNeverLaterThanMidnight() {
        val tomorrow = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            .format(java.util.Date(Days.nextMidnight() + 3_600_000))
        val v = DayView(tomorrow, listOf(e(tomorrow, "08:00", "09:00")), 0)
        assertEquals(Days.nextMidnight(), v.nextBoundary())
    }
}
