package de.rewuschel.tagesplan

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalsBackupTest {
    private fun goal(id: String, title: String = "Ziel $id", saved: Long = 1L, vararg r: Rating) =
        Goal(id, title, "", "2026-12-01", "", r.toList(), saved)

    @Test
    fun goalRatingsOnePerDaySortedAndRoundTrip() {
        var g = goal("a")
        g = g.withRating(Rating("2026-12-10", 4, "", 1L))
        g = g.withRating(Rating("2026-12-03", 2, "", 1L))
        g = g.withRating(Rating("2026-12-10", 6, "besser", 2L))
        assertEquals(listOf("2026-12-03" to 2, "2026-12-10" to 6), g.series())
        assertEquals(6, g.latest()!!.value)
        assertEquals(listOf("2026-12-03"), g.withoutRating("2026-12-10").ratings.map { it.day })
        val j = Journal().withGoal(g).withGoal(goal("b").copy(closed = "2026-12-12"))
        assertEquals(j, Journal.decode(j.toJson().toString()))
    }

    @Test
    fun withGoalReplacesInPlace() {
        val j = Journal().withGoal(goal("a")).withGoal(goal("b")).withGoal(goal("a", "neu"))
        assertEquals(listOf("a" to "neu", "b" to "Ziel b"), j.goals.map { it.id to it.title })
        assertEquals(listOf("b"), j.withoutGoal("a").goals.map { it.id })
    }

    @Test
    fun mergeKeepsNewerPerItemAndUnionsRatings() {
        val local = Journal()
            .withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 3), "", 5L))
            .withCheckIn(CheckIn("2026-12-11", mapOf("mood" to 4), "", 5L))
            .withNote(Note("n1", "2026-12-10", "", "lokal", "", 5L))
            .withGoal(goal("g", "lokal", 9L, Rating("2026-12-10", 5, "", 5L)))
            .copy(crisis = Crisis(signs = "lokal"), scales = listOf("mood"))
        val backup = Journal()
            .withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 8), "", 9L))
            .withCheckIn(CheckIn("2026-12-01", mapOf("mood" to 6), "", 1L))
            .withNote(Note("n1", "2026-12-10", "", "alt", "", 1L))
            .withNote(Note("n2", "2026-12-09", "", "nur Sicherung", "", 1L))
            .withGoal(goal("g", "alt", 1L, Rating("2026-12-01", 2, "", 1L), Rating("2026-12-10", 7, "", 1L)))
            .withGoal(goal("h"))
            .copy(crisis = Crisis(signs = "alt"), scales = listOf("sleep"))
        val m = Journal.merge(local, backup)
        assertEquals(setOf("2026-12-01", "2026-12-10", "2026-12-11"), m.checkIns.keys)
        assertEquals(8, m.checkIns["2026-12-10"]!!.values["mood"])
        assertEquals(mapOf("n1" to "lokal", "n2" to "nur Sicherung"), m.notes.associate { it.id to it.text })
        val g = m.goal("g")!!
        assertEquals("lokal", g.title)
        assertEquals(listOf("2026-12-01" to 2, "2026-12-10" to 5), g.series())
        assertEquals(listOf("g", "h"), m.goals.map { it.id })
        assertEquals("lokal", m.crisis.signs)
        assertEquals(listOf("mood"), m.scales)
        // Restoring onto an empty phone takes everything from the backup.
        val fresh = Journal.merge(Journal(), backup)
        assertEquals("alt", fresh.crisis.signs)
        assertEquals(listOf("sleep"), fresh.scales)
    }

    @Test
    fun mergeTieKeepsPhone() {
        val local = Journal().withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 3), "phone", 5L))
            .withNote(Note("n", "2026-12-10", "", "phone", "", 5L))
        val other = Journal().withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 9), "backup", 5L))
            .withNote(Note("n", "2026-12-10", "", "backup", "", 5L))
        val m = Journal.merge(local, other)
        assertEquals("phone", m.checkIns["2026-12-10"]!!.note)
        assertEquals("phone", m.notes.single().text)
    }

    @Test
    fun archiveMergeLocalWins() {
        val e = { d: String, t: String -> Entry(d, "08:00", "", t, "", "") }
        val local = mapOf("2026-12-10" to listOf(e("2026-12-10", "lokal")))
        val other = mapOf("2026-12-10" to listOf(e("2026-12-10", "alt")), "2026-12-01" to listOf(e("2026-12-01", "alt")))
        val m = Archive.merge(local, other)
        assertEquals("lokal", m["2026-12-10"]!!.single().title)
        assertEquals(2, m.size)
    }

    private fun content() = Backup.Content(
        Journal().withCheckIn(CheckIn("2026-12-10", mapOf("mood" to 7), "Notiz ä", 3L))
            .withGoal(goal("g", saved = 2L, r = arrayOf(Rating("2026-12-10", 5, "", 2L)))),
        mapOf("2026-12-10" to listOf(Entry("2026-12-10", "09:00", "10:30", "Gruppe", "Raum 1", ""))),
        1234L,
    )

    @Test
    fun backupRoundTripAndRandomized() {
        val pw = "geheim123".toCharArray()
        val a = Backup.seal(content(), pw.copyOf(), Backup.TEST_ITERATIONS)
        val b = Backup.seal(content(), pw.copyOf(), Backup.TEST_ITERATIONS)
        assertNotEquals(a.toList(), b.toList())
        assertEquals(content(), Backup.open(a, pw.copyOf()))
        assertArrayEquals("TPLB1".toByteArray(), a.copyOfRange(0, 5))
        assertTrue(!String(a, Charsets.ISO_8859_1).contains("Gruppe"))
    }

    @Test(expected = Backup.WrongPassword::class)
    fun backupWrongPassword() {
        val a = Backup.seal(content(), "geheim123".toCharArray(), Backup.TEST_ITERATIONS)
        Backup.open(a, "geheim124".toCharArray())
    }

    @Test(expected = Backup.WrongPassword::class)
    fun backupTamperedFails() {
        val a = Backup.seal(content(), "geheim123".toCharArray(), Backup.TEST_ITERATIONS)
        a[a.size - 3] = (a[a.size - 3].toInt() xor 1).toByte()
        Backup.open(a, "geheim123".toCharArray())
    }

    @Test(expected = Backup.NotABackup::class)
    fun backupRejectsOtherFiles() {
        Backup.open("hello world, not a backup at all, really not".toByteArray(), "x".toCharArray())
    }
}
