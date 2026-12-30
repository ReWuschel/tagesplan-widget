package de.rewuschel.tagesplan

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * One reflection question. Answers are stored under [key], so the wording may change.
 * [atEnd] questions look ahead to life after the stay and come up only in its last round.
 */
data class Question(val key: String, val title: String, val text: String, val atEnd: Boolean = false)

/** Answers to the reflection questions written on one day. Unanswered questions are left out. */
data class Reflection(val day: String, val answers: Map<String, String>, val savedAt: Long) {
    fun isEmpty() = answers.isEmpty()

    companion object {
        const val FIRST_STEP = "firststep"

        val QUESTIONS = listOf(
            Question("review", "Rückblick", "Was habe ich in den letzten Wochen über mich selbst gelernt?"),
            Question("perspective", "Neue Perspektiven", "Was sehe ich heute anders als vor der Reha?"),
            Question("positive", "Positive Erfahrungen", "Was hat mir besonders gutgetan – und warum?"),
            Question("needs", "Eigene Bedürfnisse", "Welche meiner Bedürfnisse habe ich bisher zu wenig beachtet?"),
            Question("letgo", "Loslassen", "Welche Gewohnheiten oder Denkweisen möchte ich hinter mir lassen?", atEnd = true),
            Question("change", "Veränderung im Alltag", "Was möchte ich konkret anders machen als vorher?", atEnd = true),
            Question("orientation", "Orientierung", "Woran werde ich merken, dass ich auf einem guten Weg bin?", atEnd = true),
            Question(FIRST_STEP, "Erster Schritt", "Was ist ein kleiner, realistischer nächster Schritt? (konkret + zeitnah)", atEnd = true),
        )
    }
}

/**
 * The stay in the clinic and how often the reflection questions come up during it.
 * Days are yyyy-MM-dd, "" when not entered. A removed stay is stored with empty days,
 * so restoring an older backup does not bring it back.
 */
data class Stay(val arrival: String = "", val departure: String = "", val pace: Int = TWO_WEEKS, val savedAt: Long = 0) {
    fun isSet() = arrival.isNotEmpty() && departure.isNotEmpty()

    /** Set or correct the arrival. A stay of the usual length, or one that would end too early, gets the usual length again. */
    fun withArrival(day: String): Stay {
        val usual = !isSet() || departure == Days.plus(arrival, USUAL_DAYS) || departure <= day
        return copy(arrival = day, departure = if (usual) Days.plus(day, USUAL_DAYS) else departure)
    }

    fun extended() = copy(departure = Days.plus(departure, EXTEND_DAYS))

    /** "5 Wochen", "5 Wochen, 3 Tage" */
    fun length(): String {
        val n = Curve.daysBetween(arrival, departure)
        val w = n / 7
        val d = n % 7
        return listOfNotNull(
            if (w > 0) (if (w == 1) "1 Woche" else "$w Wochen") else null,
            if (d > 0) (if (d == 1) "1 Tag" else "$d Tage") else null,
        ).joinToString(", ")
    }

    /**
     * Days on which the questions come up: every [pace] weeks from the arrival, and always
     * once a week before the departure. A regular day less than a week before that last one is
     * dropped. With stays of 5, 7, 9 or 11 weeks the two-week rhythm meets the last day exactly.
     */
    fun rounds(): List<String> {
        if (!isSet() || pace == OFF) return emptyList()
        val last = maxOf(Days.plus(departure, -7), Days.plus(arrival, 1))
        if (pace == END_ONLY) return listOf(last)
        return generateSequence(Days.plus(arrival, pace * 7)) { Days.plus(it, pace * 7) }
            .takeWhile { Curve.daysBetween(it, last) >= 7 }.toList() + last
    }

    /** Questions for [day]: the ones looking back during the stay, all of them from the last round on. */
    fun questions(day: String): List<Question> {
        val rounds = rounds()
        val all = rounds.size < 2 || day >= Days.plus(rounds.last(), -3)
        return if (all) Reflection.QUESTIONS else Reflection.QUESTIONS.filter { !it.atEnd }
    }

    /** The latest round up to [today] that has no answers yet, or null. Nothing is due after the departure. */
    fun due(today: String, written: Collection<Reflection>): String? {
        if (!isSet() || today > departure) return null
        return rounds().lastOrNull { it <= today }?.takeIf { !answered(it, written) }
    }

    /**
     * Next notification as (round, epoch millis). A round missed while the phone was off is
     * returned with [nowMs] while it is still due. Rounds up to [notified] are not repeated.
     */
    fun nextAlarm(written: Collection<Reflection>, notified: String, nowMs: Long): Pair<String, Long>? {
        val due = due(Days.dayOf(nowMs), written)
        for (r in rounds()) {
            if (r <= notified || answered(r, written)) continue
            val at = Days.at(r, REMIND_AT) ?: continue
            if (at > nowMs) return r to at
            if (r == due) return r to nowMs
        }
        return null
    }

    companion object {
        const val OFF = 0
        const val WEEKLY = 1
        const val TWO_WEEKS = 2
        const val END_ONLY = 99
        val PACES = listOf(TWO_WEEKS to "2 Wochen", WEEKLY to "1 Woche", END_ONLY to "Nur Ende", OFF to "Aus")

        const val USUAL_DAYS = 35
        const val EXTEND_DAYS = 14
        const val REMIND_AT = "18:00"

        /** Answers written up to three days early count for the round. */
        private fun answered(round: String, written: Collection<Reflection>) =
            written.any { it.day >= Days.plus(round, -3) }
    }
}

/** One alarm for the next reflection round. Re-armed after every change, reboot and app start. */
object ReflectionReminders {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reflection", Context.MODE_PRIVATE)
    private fun notified(ctx: Context) = prefs(ctx).getString("notified", "")!!

    private fun next(ctx: Context, nowMs: Long): Pair<String, Long>? {
        val j = runCatching { Vault.journal(ctx) }.getOrNull() ?: return null
        return j.stay.nextAlarm(j.reflections.values, notified(ctx), nowMs)
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, 9, Intent(ctx, ReflectionReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.cancel(pi)
        val now = System.currentTimeMillis()
        val (_, at) = next(ctx, now) ?: return
        // The minute does not matter here, so no exact alarm.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(at, now + 1_000), pi)
    }

    /** The stay changed: rounds already past only show in the app, they do not notify at once. */
    fun stayChanged(ctx: Context) {
        val now = System.currentTimeMillis()
        val past = runCatching { Vault.journal(ctx).stay.rounds() }.getOrDefault(emptyList())
            .lastOrNull { r -> (Days.at(r, Stay.REMIND_AT) ?: 0) <= now } ?: ""
        prefs(ctx).edit().putString("notified", past).apply()
        schedule(ctx)
    }

    fun fire(ctx: Context) {
        val now = System.currentTimeMillis()
        val hit = next(ctx, now)
        if (hit != null && hit.second <= now) {
            prefs(ctx).edit().putString("notified", hit.first).apply()
            Notify.reflection(ctx)
        }
        schedule(ctx)
    }
}

class ReflectionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = ReflectionReminders.fire(ctx)
}
