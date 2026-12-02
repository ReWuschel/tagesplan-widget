package de.rewuschel.tagesplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChangesTest {
    private fun e(start: String, end: String, title: String, place: String = "Raum 1", date: String = "2030-01-07") =
        Entry(date, start, end, title, place, "")

    private val today = "2030-01-07"
    private fun msg(old: List<Entry>, now: List<Entry>) =
        Changes.message(Plan.diff(old, now, today), now, emptySet()) { "Heute" }

    @Test
    fun cancelledAppointmentIsWrittenOut() {
        val group = e("09:00", "10:30", "Therap. Gruppe")
        val sport = e("11:00", "12:00", "Sport", "Halle")
        val m = msg(listOf(group, sport), listOf(sport))!!
        assertEquals("Termin entfällt: Heute", m.title)
        assertEquals("Entfällt: 09:00–10:30 Therap. Gruppe · Raum 1", m.text)
    }

    @Test
    fun wholeDayCancelledSaysNoneLeft() {
        val a = e("09:00", "10:00", "A")
        val b = e("11:00", "", "B", "")
        val m = msg(listOf(a, b), emptyList())!!
        assertEquals("2 Termine entfallen: Heute", m.title)
        assertEquals("Entfällt: 09:00–10:00 A · Raum 1\nEntfällt: 11:00 B\nKeine Termine mehr an diesem Tag", m.big)
    }

    @Test
    fun newTimeIsAMove() {
        val m = msg(listOf(e("09:00", "10:00", "A")), listOf(e("13:00", "14:00", "A")))!!
        assertEquals("Termin verschoben: Heute", m.title)
        assertEquals("Verschoben: A 09:00–10:00 → 13:00–14:00 · Raum 1", m.text)
    }

    @Test
    fun newPlaceIsAnEdit() {
        val m = msg(listOf(e("09:00", "10:00", "A")), listOf(e("09:00", "10:00", "A", "Raum 2")))!!
        assertEquals("Plan geändert: Heute", m.title)
        assertEquals("Geändert: 09:00–10:00 A · Raum 2 (vorher Raum 1)", m.text)
    }

    @Test
    fun mixedChangesCountInText() {
        val m = msg(listOf(e("09:00", "10:00", "A")), listOf(e("11:00", "12:00", "B")))!!
        assertEquals("Plan geändert: Heute", m.title)
        assertEquals("Entfällt: 09:00–10:00 A · Raum 1 (+1)", m.text)
        assertEquals("Entfällt: 09:00–10:00 A · Raum 1\nNeu: 11:00–12:00 B · Raum 1", m.big)
    }

    @Test
    fun newDayListsAppointments() {
        val tomorrow = e("08:00", "09:00", "A", date = "2030-01-08")
        val m = msg(emptyList(), listOf(tomorrow))!!
        assertEquals("Neuer Plan: Heute", m.title)
        assertEquals("08:00–09:00 A · Raum 1", m.text)
    }

    @Test
    fun noChangeNoMessage() {
        val a = e("09:00", "10:00", "A")
        assertNull(msg(listOf(a), listOf(a)))
    }
}
