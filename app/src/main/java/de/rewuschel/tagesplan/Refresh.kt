package de.rewuschel.tagesplan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object Refresh {
    /**
     * Logs in fresh, loads the plan, merges it into the cache and fires a
     * notification when a new or changed day shows up. Throws LoginException
     * on bad credentials.
     */
    private val lock = Mutex()

    suspend fun run(ctx: Context, notify: Boolean = true) = withContext(Dispatchers.IO) { lock.withLock {
        // Logged out (or a worker left over from before logout): nothing to do, no error to show.
        val (email, pw) = Store.creds(ctx) ?: return@withLock
        try {
            val client = PlanClient()
            client.login(email, pw)
            val page = client.fetchPlanPage()
            val fresh = Plan.parse(page)
            val old = Plan.decode(Store.planJson(ctx))
            val firstLoad = Store.updatedAt(ctx) == 0L
            val today = Days.today()
            val merged = Plan.merge(old, fresh, today, todayEmpty = page.optString("component") == "TherapyPlan")
            Store.recordTypes(ctx, fresh)
            Store.savePlan(ctx, Plan.encode(merged))
            // Keep every fetched day for the history; the plan cache drops past days.
            runCatching { Vault.archivePlan(ctx, merged, today) }
            // No notification on the very first load after login.
            if (notify && !firstLoad) {
                val change = Plan.diff(old, merged, today, Store.hidden(ctx))
                if (change.any()) Notify.planChanged(ctx, change, merged)
            }
        } catch (e: BadCredentials) {
            // Password changed or account blocked: stop logging in every 30 minutes with it,
            // which could lock the portal account. The user logs in again in the app.
            if (notify) {
                Store.clearCreds(ctx)
                cancel(ctx)
                Store.saveError(ctx, "Anmeldung abgelehnt – bitte neu anmelden")
            } else {
                Store.saveError(ctx, e.message ?: "Anmeldung fehlgeschlagen")
            }
            throw e
        } catch (e: java.io.IOException) {
            Store.saveError(ctx, "Keine Verbindung" + Store.updatedAt(ctx).let { if (it > 0) " · Stand " + Days.clock(it) else "" })
            throw e
        } catch (e: Exception) {
            Store.saveError(ctx, e.message ?: "Fehler")
            throw e
        } finally {
            PlanWidgetProvider.updateAll(ctx)
            Reminders.schedule(ctx)
            Updates.check(ctx)
        }
    } }

    /** Stop background work and alarms after logout. */
    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork("plan-refresh")
        WorkManager.getInstance(ctx).cancelUniqueWork("plan-refresh-now")
        Reminders.schedule(ctx)
    }

    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES).setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("plan-refresh", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun now(ctx: Context) {
        // No network constraint: offline it fails at once and shows "Keine Verbindung" instead of hanging on "Lädt …".
        val req = OneTimeWorkRequestBuilder<RefreshWorker>().build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("plan-refresh-now", ExistingWorkPolicy.REPLACE, req)
    }
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        Refresh.run(applicationContext); Result.success()
    } catch (e: LoginException) {
        Result.failure()
    } catch (e: Exception) {
        Result.retry()
    }
}
