package de.rewuschel.tagesplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalTest {
    private fun e(date: String, start: String, title: String = "T$start") = Entry(date, start, "", title, "", "")

    @Test
    fun journalRoundTripsThroughJson() {
        val j = Journal()
            .withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 7, "tension" to 3), "ok", 5L))
            .withNote(Note("a", "2026-12-10", "Einzelgespräch", "Schlaf ansprechen", "", 6L))
            .withNote(Note("b", "2026-12-09", "", "Allgemein", "2026-12-11", 7L))
            .copy(crisis = Crisis(signs = "grübeln", people = "Anna 0151 2345678"), scales = listOf("mood", "anxiety"))
        assertEquals(j, Journal.decode(j.toJson().toString()))
    }

    @Test
    fun emptyCheckInRemovesDayAndBadValuesAreClamped() {
        val j = Journal().withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 4), "", 1L))
        assertTrue(j.withCheckIn(CheckIn("2026-12-10", emptyMap(), " ", 2L)).checkIns.isEmpty())
        val raw = """{"checkIns":[{"day":"2026-12-10","values":{"mood":14},"note":"","savedAt":1}],"scales":["mood","nope"]}"""
        val d = Journal.decode(raw)
        assertEquals(10, d.checkIns["2026-12-10"]!!.values["mood"])
        assertEquals(listOf("mood"), d.scales)
        assertEquals(Journal.DEFAULT_SCALES, Journal.decode(null).scales)
    }

    @Test
    fun seriesIsSortedAndLimitedToRange() {
        val j = Journal()
            .withCheckIn(CheckIn("2026-12-12", mapOf("mood" to 5), "", 1L))
            .withCheckIn(CheckIn("2026-12-01", mapOf("mood" to 2), "", 1L))
            .withCheckIn(CheckIn("2026-12-11", mapOf("sleep" to 8), "", 1L))
            .withCheckIn(CheckIn("2026-11-01", mapOf("mood" to 9), "", 1L))
        assertEquals(listOf("2026-12-01" to 2, "2026-12-12" to 5), j.series("mood", "2026-11-15", "2026-12-14"))
    }

    @Test
    fun openNotesOnlyForTargetAndNotDone() {
        val j = Journal()
            .withNote(Note("1", "2026-12-12", "Einzel", "b", "", 2L))
            .withNote(Note("2", "2026-12-10", "Einzel", "a", "", 1L))
            .withNote(Note("3", "2026-12-10", "Einzel", "c", "2026-12-11", 1L))
            .withNote(Note("4", "2026-12-10", "Gruppe", "d", "", 1L))
        assertEquals(listOf("a", "b"), j.openNotes("Einzel").map { it.text })
        assertEquals(listOf("1", "3", "4"), j.withoutNote("2").notes.map { it.id }.sorted())
    }

    @Test
    fun archiveKeepsPastDaysAndFollowsPlanFromToday() {
        val old = mapOf(
            "2026-12-10" to listOf(e("2026-12-10", "08:00")),
            "2026-12-14" to listOf(e("2026-12-14", "08:00")),
            "2026-12-15" to listOf(e("2026-12-15", "09:00")),
        )
        // Plan cache after a fetch: today changed, tomorrow gone.
        val plan = listOf(e("2026-12-14", "10:00"))
        val next = Archive.update(old, plan, "2026-12-14")
        assertEquals(setOf("2026-12-10", "2026-12-14"), next.keys)
        assertEquals("10:00", next["2026-12-14"]!!.single().start)
        assertEquals(next, Archive.decode(Archive.encode(next)))
    }

    @Test
    fun phonesFoundPerLine() {
        val found = Phones.find("Anna 0151 2345678\nohne Nummer\nStation: +49 (30) 123-456\nPLZ 12")
        assertEquals(listOf("Anna" to "01512345678", "Station" to "+4930123456"), found)
    }

    @Test
    fun nextAppointmentOfType() {
        val plan = listOf(e("2026-12-14", "08:00", "Einzel"), e("2026-12-14", "15:00", "Einzel"), e("2026-12-16", "09:00", "Einzel"))
        assertEquals("15:00", Notes.next(plan, "Einzel", "2026-12-14", "12:00")!!.start)
        assertEquals("2026-12-16", Notes.next(plan, "Einzel", "2026-12-14", "16:00")!!.date)
        assertNull(Notes.next(plan, "Gruppe", "2026-12-14", "12:00"))
    }

    @Test
    fun daysBetweenAcrossMonths() {
        assertEquals(31, Curve.daysBetween("2026-11-30", "2026-12-31"))
        assertEquals(-1, Curve.daysBetween("2026-12-01", "2026-11-30"))
    }

    @Test
    fun daysPlusAcrossMonthYearAndLeap() {
        assertEquals("2027-01-01", Days.plus("2026-12-31", 1))
        assertEquals("2026-11-30", Days.plus("2026-12-01", -1))
        assertEquals("2028-02-29", Days.plus("2028-02-28", 1))
        assertEquals("2026-03-01", Days.plus("2026-02-28", 1))
        assertEquals("2026-12-14", Days.plus("2026-12-14", 0))
        assertEquals("garbage", Days.plus("garbage", 3))
    }

    @Test
    fun daysFullAndDayOf() {
        assertEquals("05.01.2027", Days.full("2027-01-05"))
        assertEquals("nope", Days.full("nope"))
        val ms = Days.at("2026-12-31", "23:30")!!
        assertEquals("2026-12-31", Days.dayOf(ms))
        assertEquals("2027-01-01", Days.dayOf(ms + 60 * 60 * 1000L))
    }

    @Test
    fun withCheckInReplacesExistingDay() {
        val j = Journal()
            .withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 4, "sleep" to 6), "alt", 1L))
            .withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 8), "neu", 2L))
        assertEquals(1, j.checkIns.size)
        assertEquals(mapOf("mood" to 8), j.checkIns["2026-12-10"]!!.values)
        assertEquals("neu", j.checkIns["2026-12-10"]!!.note)
    }

    @Test
    fun phonesEdgeCases() {
        assertTrue(Phones.find("").isEmpty())
        assertTrue(Phones.find("Notruf 112").isEmpty())
        assertTrue(Phones.find("Zahl 1234").isEmpty())
        assertEquals(listOf("Auskunft" to "11833"), Phones.find("Auskunft 11833"))
        assertEquals(listOf("Arztruf" to "116117"), Phones.find("Arztruf: 116117"))
        assertEquals(listOf("0151 2345678" to "01512345678"), Phones.find("0151 2345678"))
    }
}
