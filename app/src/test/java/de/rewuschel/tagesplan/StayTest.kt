package de.rewuschel.tagesplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StayTest {
    private val stay = Stay().withArrival("2026-12-01")
    private fun written(vararg days: String) = days.map { Reflection(it, mapOf("review" to "x"), 1L) }
    private fun at(day: String, time: String) = Days.at(day, time)!!

    @Test
    fun usualStayAndExtension() {
        assertEquals("2027-01-05", stay.departure)
        assertEquals("5 Wochen", stay.length())
        assertEquals(listOf("2026-12-15", "2026-12-29"), stay.rounds())
        val longer = stay.extended()
        assertEquals("7 Wochen", longer.length())
        assertEquals(listOf("2026-12-15", "2026-12-29", "2027-01-12"), longer.rounds())
    }

    @Test
    fun arrivalCorrectionMovesOnlyUsualDeparture() {
        assertEquals("2027-01-07", stay.withArrival("2026-12-03").departure)
        assertEquals("2027-01-19", stay.extended().withArrival("2026-12-03").departure)
        assertEquals("2027-03-08", stay.extended().withArrival("2027-02-01").departure)
    }

    @Test
    fun paces() {
        assertEquals(listOf("2026-12-08", "2026-12-15", "2026-12-22", "2026-12-29"), stay.copy(pace = Stay.WEEKLY).rounds())
        assertEquals(listOf("2026-12-29"), stay.copy(pace = Stay.END_ONLY).rounds())
        assertTrue(stay.copy(pace = Stay.OFF).rounds().isEmpty())
        assertTrue(Stay().rounds().isEmpty())
        // Regular day 2026-12-29 is only 4 days before the last round: dropped.
        assertEquals(listOf("2026-12-15", "2027-01-02"), stay.copy(departure = "2027-01-09").rounds())
        assertEquals(listOf("2026-12-02"), stay.copy(departure = "2026-12-04").rounds())
    }

    @Test
    fun roundsAcrossDaylightSaving() {
        assertEquals(listOf("2027-03-29", "2027-04-12"), Stay().withArrival("2027-03-15").rounds())
        assertEquals("5 Wochen", Stay().withArrival("2027-03-15").length())
    }

    @Test
    fun dueUntilAnsweredOrDeparture() {
        assertNull(stay.due("2026-12-14", emptyList()))
        assertEquals("2026-12-15", stay.due("2026-12-15", emptyList()))
        assertEquals("2026-12-15", stay.due("2026-12-20", written("2026-12-11")))
        assertNull(stay.due("2026-12-20", written("2026-12-12")))
        assertEquals("2026-12-29", stay.due("2027-01-05", written("2026-12-16")))
        assertNull(stay.due("2027-01-06", emptyList()))
    }

    @Test
    fun questionsGrowInLastRound() {
        val back = listOf("review", "perspective", "positive", "needs")
        assertEquals(back, stay.questions("2026-12-15").map { it.key })
        assertEquals(back, stay.questions("2026-12-25").map { it.key })
        assertEquals(8, stay.questions("2026-12-26").size)
        assertEquals(8, stay.questions("2027-02-01").size)
        // An extension moves the last round, so the short set comes back.
        assertEquals(4, stay.extended().questions("2026-12-29").size)
        for (s in listOf(Stay(), stay.copy(pace = Stay.OFF), stay.copy(pace = Stay.END_ONLY)))
            assertEquals(8, s.questions("2026-12-15").size)
    }

    @Test
    fun alarms() {
        val first = "2026-12-15" to at("2026-12-15", "18:00")
        assertEquals(first, stay.nextAlarm(emptyList(), "", at("2026-12-02", "09:00")))
        // Fired: the next one. Phone was off: still sent while due, but never twice.
        assertEquals("2026-12-29", stay.nextAlarm(emptyList(), "2026-12-15", at("2026-12-15", "18:01"))!!.first)
        val late = at("2026-12-17", "09:00")
        assertEquals("2026-12-15" to late, stay.nextAlarm(emptyList(), "", late))
        assertEquals("2026-12-29", stay.nextAlarm(written("2026-12-16"), "", late)!!.first)
        assertNull(stay.nextAlarm(emptyList(), "", at("2027-01-06", "09:00")))
    }

    @Test
    fun roundTripAndMerge() {
        val j = Journal(stay = stay.copy(savedAt = 5L)).withReflection(Reflection("2026-12-15", mapOf("review" to "ä"), 5L))
        assertEquals(j, Journal.decode(j.toJson().toString()))
        assertFalse(j.isEmpty())
        assertTrue(j.withReflection(Reflection("2026-12-15", emptyMap(), 6L)).reflections.isEmpty())
        // Journals from 1.7 have neither.
        assertEquals(Journal(), Journal.decode("""{"v":1}"""))

        val other = Journal(stay = stay.extended().copy(savedAt = 9L))
            .withReflection(Reflection("2026-12-15", mapOf("review" to "alt"), 1L))
            .withReflection(Reflection("2026-12-29", mapOf("needs" to "neu"), 1L))
        val m = Journal.merge(j, other)
        assertEquals("2027-01-19", m.stay.departure)
        assertEquals(listOf("ä", null), listOf("2026-12-15", "2026-12-29").map { m.reflections[it]!!.answers["review"] })
        // A stay removed on the phone after the backup stays removed.
        assertFalse(Journal.merge(Journal(stay = Stay(savedAt = 10L)), other).stay.isSet())
    }
}
