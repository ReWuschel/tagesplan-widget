package de.rewuschel.tagesplan

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object Notify {
    // "plan" was IMPORTANCE_DEFAULT; a channel's importance cannot change after creation,
    // so plan changes moved to a new channel that pops up on screen.
    private const val OLD_CHANNEL = "plan"
    private const val CHANNEL = "plan-change"
    private const val REMIND = "remind"
    private const val UPDATE = "update"
    private const val REFLECT = "reflect"

    private fun channel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(OLD_CHANNEL) != null) nm.deleteNotificationChannel(OLD_CHANNEL)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Planänderungen", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Meldung, wenn ein Termin dazukommt, entfällt oder sich ändert"
                }
            )
        }
        if (nm.getNotificationChannel(REMIND) == null) {
            nm.createNotificationChannel(
                NotificationChannel(REMIND, "Erinnerung vor Terminen", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Ein paar Minuten vor jedem Termin"
                }
            )
        }
        if (nm.getNotificationChannel(UPDATE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(UPDATE, "App-Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Neue Version der App verfügbar"
                }
            )
        }
        if (nm.getNotificationChannel(REFLECT) == null) {
            nm.createNotificationChannel(
                NotificationChannel(REFLECT, "Reflexionsfragen", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Erinnerung an die Reflexionsfragen während des Aufenthalts"
                }
            )
        }
        return nm
    }

    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Permission granted, app notifications on, and the plan-change channel not muted by the user. */
    fun planAlertsOn(ctx: Context): Boolean {
        if (!allowed(ctx)) return false
        val nm = channel(ctx)
        if (!nm.areNotificationsEnabled()) return false
        return nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /**
     * Appointment titles are health data. On the lock screen show only a neutral
     * line; the details appear after unlock.
     */
    private fun android.app.Notification.Builder.private(ctx: Context, channel: String, text: String) = apply {
        setVisibility(android.app.Notification.VISIBILITY_PRIVATE)
        setPublicVersion(
            android.app.Notification.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(0xFFFFCC00.toInt())
                .setContentTitle("Tagesplan")
                .setContentText(text)
                .build()
        )
    }

    fun planChanged(ctx: Context, change: PlanChange, entries: List<Entry>) {
        if (!allowed(ctx)) return
        val msg = Changes.message(change, entries, Store.hidden(ctx)) { Days.relative(it) + ", " + Days.short(it) } ?: return
        val (title, text, big) = msg

        val open = PendingIntent.getActivity(
            ctx, 2, LoginActivity.open(ctx, LoginActivity.Tab.PLAN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFFCC00.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(android.app.Notification.BigTextStyle().bigText(big))
            .setCategory(android.app.Notification.CATEGORY_EVENT)
            .private(ctx, CHANNEL, "Dein Plan hat sich geändert")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        channel(ctx).notify(1, n)
    }

    fun reminder(ctx: Context, e: Entry, minutes: Int) {
        if (!allowed(ctx)) return
        // Open notes for this kind of appointment: say how many, and open them on tap.
        val notes = runCatching { Vault.journal(ctx).openNotes(e.title).size }.getOrDefault(0)
        val target = if (notes > 0) LoginActivity.open(ctx, LoginActivity.Tab.NOTES, LoginActivity.EXTRA_TARGET to e.title)
        else LoginActivity.open(ctx, LoginActivity.Tab.PLAN)
        // One request code per appointment: extras do not make PendingIntents distinct,
        // so a shared code would let the newest reminder retarget older ones.
        val open = PendingIntent.getActivity(
            ctx, Reminders.key(e).hashCode(), target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val noteText = when (notes) { 0 -> ""; 1 -> "1 Notiz zum Ansprechen"; else -> "$notes Notizen zum Ansprechen" }
        val sub = listOf(e.place, e.note, noteText).filter { it.isNotBlank() }.joinToString(" · ")
        val n = android.app.Notification.Builder(ctx, REMIND)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFFCC00.toInt())
            .setContentTitle("In $minutes Min: ${e.title}")
            .setContentText("${e.start}" + (if (e.end.isNotEmpty()) "–${e.end}" else "") + (if (sub.isNotEmpty()) " · $sub" else ""))
            .setStyle(android.app.Notification.BigTextStyle())
            .setCategory(android.app.Notification.CATEGORY_REMINDER)
            .private(ctx, REMIND, "Termin in $minutes Min.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(minutes * 60_000L + 15 * 60_000L)
            .build()
        channel(ctx).notify(Reminders.key(e).hashCode(), n)
    }

    /** A round of reflection questions is due. Opens the goals tab, where it stays until answered. */
    fun reflection(ctx: Context) {
        if (!allowed(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, 10, LoginActivity.open(ctx, LoginActivity.Tab.GOALS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = android.app.Notification.Builder(ctx, REFLECT)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFFCC00.toInt())
            .setContentTitle("Zeit für deine Reflexionsfragen")
            .setContentText("Wenn es gerade passt. Du findest sie im Tab „Ziele“.")
            .setCategory(android.app.Notification.CATEGORY_REMINDER)
            .private(ctx, REFLECT, "Du hast eine Erinnerung")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        channel(ctx).notify(5, n)
    }

    fun update(ctx: Context, info: Updates.Info) {
        if (!allowed(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, 6, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updates.PAGE)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = android.app.Notification.Builder(ctx, UPDATE)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFFCC00.toInt())
            .setContentTitle("Tagesplan ${info.name} ist da")
            .setContentText(info.notes.ifEmpty { "Tippen zum Herunterladen" })
            .setStyle(android.app.Notification.BigTextStyle().bigText(info.notes.ifEmpty { "Tippen zum Herunterladen" }))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        channel(ctx).notify(3, n)
    }

    /** The installer needs one tap (first self-update, or Android 11 and older). */
    fun installReady(ctx: Context, confirm: Intent, name: String) {
        if (!allowed(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, 8, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = android.app.Notification.Builder(ctx, UPDATE)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFFCC00.toInt())
            .setContentTitle("Tagesplan $name bereit")
            .setContentText("Tippen zum Installieren")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        channel(ctx).notify(3, n)
    }
}
