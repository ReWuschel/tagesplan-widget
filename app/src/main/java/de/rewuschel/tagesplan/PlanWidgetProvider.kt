package de.rewuschel.tagesplan

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.RemoteViews

class PlanWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        updateAll(ctx)
        if (Store.creds(ctx) != null) Refresh.schedule(ctx)
    }

    override fun onDisabled(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(tickIntent(ctx))
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        when (intent.action) {
            ACTION_REFRESH -> {
                Store.saveError(ctx, "Lädt …")
                updateAll(ctx)
                Refresh.now(ctx)
            }
            ACTION_TICK -> updateAll(ctx)
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                updateAll(ctx)
                Reminders.schedule(ctx)
                ReflectionReminders.schedule(ctx)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "de.rewuschel.tagesplan.REFRESH"
        const val ACTION_TICK = "de.rewuschel.tagesplan.TICK"

        private fun tickIntent(ctx: Context) = PendingIntent.getBroadcast(
            ctx, 3, Intent(ctx, PlanWidgetProvider::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, PlanWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val view = DayView.load(ctx)
            ids.forEach { render(ctx, mgr, it, view) }
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.list)
            // Keep the current/next appointment in view. setScrollPosition only makes the given
            // row visible, so aim one row past it: both it and the following one show.
            // Sent as a partial update after the data change, else the host keeps the old scroll.
            val focus = view.entries.indices.firstOrNull { view.state(it) != RowState.DONE }
            if (focus != null) {
                val scroll = RemoteViews(ctx.packageName, R.layout.widget)
                scroll.setScrollPosition(R.id.list, minOf(view.entries.size - 1, focus + 1))
                mgr.partiallyUpdateAppWidget(ids, scroll)
            }
            scheduleTick(ctx, view)
        }

        /**
         * Re-render at the next start/end time so the highlight moves without a
         * network refresh. Exact when allowed, else a windowed alarm.
         */
        private fun scheduleTick(ctx: Context, view: DayView) {
            val at = view.nextBoundary()
            val am = ctx.getSystemService(AlarmManager::class.java)
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExact(AlarmManager.RTC, at, tickIntent(ctx))
            } else {
                am.setWindow(AlarmManager.RTC, at, 60_000, tickIntent(ctx))
            }
        }

        private fun render(ctx: Context, mgr: AppWidgetManager, id: Int, view: DayView) {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val loggedIn = Store.creds(ctx) != null
            v.setTextViewText(R.id.title, Days.long(view.day))
            v.setTextViewText(R.id.relative, Days.relative(view.day))

            val err = Store.error(ctx)
            val at = Store.updatedAt(ctx)
            val status = when {
                !loggedIn -> "Zum Anmelden tippen"
                err != null -> err
                at > 0 -> "Stand " + Days.clock(at) + if (view.hiddenCount > 0) " · ${view.hiddenCount} ausgeblendet" else ""
                else -> ""
            }
            v.setTextViewText(R.id.status, status)

            val listIntent = Intent(ctx, PlanListService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            v.setRemoteAdapter(R.id.list, listIntent)
            v.setEmptyView(R.id.list, R.id.empty)
            v.setTextViewText(
                R.id.empty,
                when {
                    !loggedIn -> "Nicht angemeldet"
                    at == 0L -> "Noch kein Plan geladen"
                    else -> "Keine Termine"
                }
            )

            val refresh = PendingIntent.getBroadcast(
                ctx, 0, Intent(ctx, PlanWidgetProvider::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.refresh, refresh)
            v.setViewVisibility(R.id.refresh, if (loggedIn) View.VISIBLE else View.GONE)

            val open = PendingIntent.getActivity(
                ctx, 1, LoginActivity.open(ctx, LoginActivity.Tab.PLAN),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.header, open)
            v.setOnClickPendingIntent(R.id.empty, open)
            v.setPendingIntentTemplate(R.id.list, open)

            mgr.updateAppWidget(id, v)
        }
    }
}
