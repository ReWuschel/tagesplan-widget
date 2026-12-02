package de.rewuschel.tagesplan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanParserTest {
    private fun fixture() = JSONObject(javaClass.classLoader!!.getResource("plan.json")!!.readText())

    @Test
    fun parsesPortalShape() {
        val list = PlanParser.parse(fixture())
        assertEquals(7, list.size)
        val first = list.first()
        assertEquals("2030-01-07", first.date)
        assertEquals("08:00", first.start)
        assertEquals("08:15", first.end)
        assertEquals("Sprechstunde", first.title)
        assertEquals("Raum 2", first.place)
        assertEquals("Fr. Muster", first.note)
        val aqua = list.first { it.title == "Aquafitness" }
        assertEquals(true, aqua.note.startsWith("Fr. Muster · Vor Ort"))
        assertEquals("Bitte melden Sie sich NUR in der Pflege", list.last().title)
    }

    @Test
    fun roundTripsCache() {
        val list = PlanParser.parse(fixture())
        assertEquals(list, Plan.decode(Plan.encode(list)))
    }
}
