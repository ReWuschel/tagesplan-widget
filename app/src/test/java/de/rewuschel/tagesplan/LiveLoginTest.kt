package de.rewuschel.tagesplan

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Runs against the real portal only when ~/.config/planwidget.env exists. */
class LiveLoginTest {
    @Test
    fun logsInAndParses() {
        val f = File(System.getProperty("user.home"), ".config/planwidget.env")
        assumeTrue(f.exists())
        val env = f.readLines().filter { "=" in it }.associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
        val c = PlanClient()
        c.login(env.getValue("DBKG_EMAIL"), env.getValue("DBKG_PASS"))
        val list = PlanParser.parse(c.fetchPlanPage())
        println("live entries: ${list.size}; first: ${list.firstOrNull()?.let { it.start + " " + it.title }}")
        assertTrue(list.isNotEmpty())
    }

    @Test(expected = LoginException::class)
    fun rejectsWrongPassword() {
        PlanClient().login("nobody@example.invalid", "wrong")
    }
}
