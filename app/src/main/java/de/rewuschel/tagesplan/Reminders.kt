package de.rewuschel.tagesplan

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Optional "in N minutes" reminders. Keeps a single exact alarm for the next
 * visible appointment; when it fires it posts the reminder and arms the next one.
 */
object Reminders {
    val CHOICES = listOf(0, 5, 10, 15, 20, 30)

    private fun intent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 4, Intent(ctx, ReminderReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Next entry whose reminder time is still ahead, with that time. */
    fun next(ctx: Context, minutes: Int, nowMs: Long = System.currentTimeMillis()): Pair<Entry, Long>? {
        if (minutes <= 0) return null
        val hidden = Store.hidden(ctx)
        val done = Store.reminded(ctx)
        return Plan.decode(Store.planJson(ctx))
            .asSequence()
            .filter { it.title !in hidden && it.start.isNotEmpty() && key(it) !in done }
            .mapNotNull { e -> Days.at(e.date, e.start)?.let { e to it - minutes * 60_000L } }
            .filter { it.second > nowMs - 60_000 }
            .minByOrNull { it.second }
    }

    fun key(e: Entry) = "${e.date} ${e.start} ${e.title}"

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = intent(ctx)
        am.cancel(pi)
        val (_, at) = next(ctx, Store.remindMinutes(ctx)) ?: return
        val whenMs = maxOf(at, System.currentTimeMillis() + 1_000)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, whenMs, 60_000, pi)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val minutes = Store.remindMinutes(ctx)
        // next() includes reminders due up to a minute ago, so the one that just fired is found.
        val hit = Reminders.next(ctx, minutes)
        if (hit != null && hit.second <= System.currentTimeMillis() + 90_000) {
            Store.markReminded(ctx, Reminders.key(hit.first))
            Notify.reminder(ctx, hit.first, minutes)
        }
        Reminders.schedule(ctx)
    }
}

/** Re-arm alarms after a reboot or app update; alarms do not survive either. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminders.schedule(ctx)
        ReflectionReminders.schedule(ctx)
        PlanWidgetProvider.updateAll(ctx)
        if (Store.creds(ctx) != null) Refresh.schedule(ctx)
    }
}
