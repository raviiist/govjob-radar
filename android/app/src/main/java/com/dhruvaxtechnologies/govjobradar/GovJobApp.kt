package com.dhruvaxtechnologies.govjobradar

import android.app.Application
import okio.Path.Companion.toOkioPath
import coil3.request.crossfade
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkInfo
import com.dhruvaxtechnologies.govjobradar.admin.AdminRepo
import com.dhruvaxtechnologies.govjobradar.data.Prefs
import com.dhruvaxtechnologies.govjobradar.data.Repository
import com.dhruvaxtechnologies.govjobradar.report.FirebaseBridge
import com.dhruvaxtechnologies.govjobradar.report.Reporter
import com.dhruvaxtechnologies.govjobradar.sync.Notifier
import com.dhruvaxtechnologies.govjobradar.sync.Scheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GovJobApp : Application(), coil3.SingletonImageLoader.Factory {
    /** Photos load from Wikimedia onto the phone; at most 60 MB kept in the phone's cache. */
    override fun newImageLoader(context: coil3.PlatformContext): coil3.ImageLoader = coil3.ImageLoader.Builder(context)
        .components {
            // Wikimedia refuses picture requests from apps that don't say who they are.
            add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = {
                okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder()
                        .header("User-Agent", "GovJobRadar/${BuildConfig.VERSION_NAME} (Android; https://github.com/raviiist/govjob-radar)").build())
                }.build()
            }))
        }
        .diskCache {
            coil3.disk.DiskCache.Builder()
                .directory(context.cacheDir.resolve("photos").toOkioPath())
                .maxSizeBytes(60L * 1024 * 1024).build()
        }
        .crossfade(true)
        .build()

    lateinit var prefs: Prefs
    lateinit var repo: Repository
    lateinit var reporter: Reporter
    lateinit var admin: AdminRepo
    lateinit var billing: com.dhruvaxtechnologies.govjobradar.data.Billing

    /** Trial running, app bought, or the developer signed in. */
    fun fullAccess(): Boolean = billing.unlocked.value || billing.trialActive || admin.isAdmin()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        reporter = Reporter(this, prefs)
        reporter.installCrashHandler()
        repo = Repository(this, prefs)
        admin = AdminRepo(this)
        billing = com.dhruvaxtechnologies.govjobradar.data.Billing(this, scope)
        billing.start()
        FirebaseBridge.init(this)
        Notifier.createChannels(this)
        Scheduler.scheduleNightly(this, prefs.profile.value.wifiOnly, ExistingPeriodicWorkPolicy.KEEP)
        scope.launch {
            reporter.sendPendingCrash()
            reporter.flush()
        }
    }

    /**
     * Called whenever the app comes to the screen: catches the "should have happened but
     * didn't" cases on the phone and reports them to Admin > Errors.
     */
    fun healthCheckOnOpen() = scope.launch {
        if (!prefs.profile.value.onboarded) return@launch
        val state = Scheduler.nightlyState(this@GovJobApp)
        if (state == null || state == WorkInfo.State.CANCELLED || state == WorkInfo.State.FAILED) {
            Scheduler.scheduleNightly(this@GovJobApp, prefs.profile.value.wifiOnly)
            reporter.report("APP_WORK_MISSING", "Nightly update job was '$state' on this phone; re-scheduled.", "warning", minGapHours = 72)
        }
        val now = System.currentTimeMillis()
        val ok = prefs.lastSyncOk
        if (ok > 0 && now - ok > 72 * 3_600_000L) {
            reporter.report("APP_SYNC_STALE",
                "No successful nightly update for ${(now - ok) / 3_600_000L} h (work state: $state, " +
                    "fail streak: ${prefs.syncFailStreak}). Possibly battery optimisation.", "warning", minGapHours = 72)
        }
        // Foreground catch-up when the night update was missed (silent; no notification).
        if (now - ok > 20 * 3_600_000L) {
            val r = repo.refresh()
            if (r !is com.dhruvaxtechnologies.govjobradar.data.SyncResult.Failed) {
                prefs.lastSyncOk = System.currentTimeMillis()
                prefs.syncFailStreak = 0
                Scheduler.syncReminders(this@GovJobApp)
            }
        }
    }
}
