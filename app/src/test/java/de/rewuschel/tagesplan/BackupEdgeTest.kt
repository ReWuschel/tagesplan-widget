package de.rewuschel.tagesplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer

class BackupEdgeTest {
    private val pw = "geheimes-passwort".toCharArray()
    private val it0 = Backup.TEST_ITERATIONS

    private fun goal(id: String, saved: Long = 1L, vararg r: Rating) =
        Goal(id, "Ziel $id", "", "2026-12-01", "", r.toList(), saved)

    private fun sealed(): ByteArray =
        Backup.seal(Backup.Content(Journal().withGoal(goal("a")), emptyMap(), 7L), pw, it0)

    private fun assertNotABackup(bytes: ByteArray) {
        try {
            Backup.open(bytes, pw)
            fail("expected NotABackup")
        } catch (e: Backup.NotABackup) {
        }
    }

    @Test
    fun truncatedFilesAreNotABackup() {
        val b = sealed()
        assertNotABackup(ByteArray(0))
        assertNotABackup(b.copyOf(5))
        assertNotABackup(b.copyOf(5 + 4 + 16 + 12 + 16)) // header + tag only, no payload
    }

    @Test
    fun iterationsOutOfRangeAreNotABackup() {
        for (bad in listOf(0, -1, 999, 9_999, 5_000_001, Int.MAX_VALUE)) {
            val b = sealed()
            ByteBuffer.wrap(b).putInt(5, bad)
            assertNotABackup(b)
        }
    }

    @Test
    fun iterationsFieldIsAuthenticatedByKey() {
        // Valid but different iteration count derives another key: opening must not succeed.
        val b = sealed()
        ByteBuffer.wrap(b).putInt(5, 10_000)
        try {
            Backup.open(b, pw)
            fail("expected WrongPassword")
        } catch (e: Backup.WrongPassword) {
        }
    }

    @Test
    fun decodeRejectsWrongOrMissingApp() {
        for (j in listOf("{}", """{"app":"other","journal":{}}""")) {
            try {
                Backup.decode(j)
                fail("expected NotABackup for $j")
            } catch (e: Backup.NotABackup) {
            }
        }
    }

    @Test
    fun decodeToleratesMissingParts() {
        val c = Backup.decode("""{"app":"tagesplan"}""")
        assertTrue(c.journal.isEmpty())
        assertTrue(c.archive.isEmpty())
        assertEquals(0L, c.created)
    }

    @Test
    fun mergeConflictingRatingsNewerSavedAtWins() {
        val local = Journal().withGoal(
            goal("g", 5L, Rating("2026-12-10", 3, "lokal", 10L), Rating("2026-12-11", 4, "lokal", 2L)),
        )
        val other = Journal().withGoal(
            goal("g", 4L, Rating("2026-12-10", 9, "alt", 5L), Rating("2026-12-11", 8, "neu", 6L)),
        )
        val g = Journal.merge(local, other).goal("g")!!
        assertEquals(listOf("2026-12-10" to 3, "2026-12-11" to 8), g.series())
        assertEquals("neu", g.ratings.last().note)
        assertEquals(5L, g.savedAt) // goal meta from the newer goal save
    }

    @Test
    fun mergeGoalOrderLocalFirstNewAppended() {
        val local = Journal().withGoal(goal("c")).withGoal(goal("a"))
        val other = Journal().withGoal(goal("a")).withGoal(goal("x")).withGoal(goal("c")).withGoal(goal("y"))
        assertEquals(listOf("c", "a", "x", "y"), Journal.merge(local, other).goals.map { it.id })
    }

    @Test
    fun mergeWithEmptyLocalTakesBackup() {
        val other = Journal().withGoal(goal("a")).copy(scales = listOf("sleep"), crisis = Crisis(signs = "x"))
        val m = Journal.merge(Journal(), other)
        assertEquals(other, m)
    }

    @Test
    fun isEmptyCases() {
        assertTrue(Journal().isEmpty())
        assertFalse(Journal().withGoal(goal("a")).isEmpty())
        assertFalse(Journal().withNote(Note("n", "2026-12-01", "", "t", "", 1L)).isEmpty())
        assertFalse(Journal().copy(crisis = Crisis(signs = "x")).isEmpty())
        assertFalse(Journal().withCheckIn(CheckIn("2026-12-01", mapOf("mood" to 3), "", 1L)).isEmpty())
    }
}
