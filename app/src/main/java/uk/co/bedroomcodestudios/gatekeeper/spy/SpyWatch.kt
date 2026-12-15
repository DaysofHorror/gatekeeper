package uk.co.bedroomcodestudios.gatekeeper.spy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uk.co.bedroomcodestudios.gatekeeper.R
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.ui.MainActivity
import uk.co.bedroomcodestudios.gatekeeper.watch.Alerts
import uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSampler

/**
 * Background guards for the Spy check:
 *  - every 6 hours: look for new spy apps, new snooping certificates, and apps that gained
 *    access to the mic, camera, location, texts, screen reading and so on;
 *  - every 15 minutes (optional, while out): listen for tracker tags travelling with you.
 */
object SpyWatch {
    private const val APPS_JOB = 4713
    private const val TAGS_JOB = 4714
    private const val CHANNEL = "spy_check"

    fun ensureScheduled(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (SpyStore.backgroundWatch.value && js.getPendingJob(APPS_JOB) == null) scheduleApps(context)
        TagFinder.init()
        if (TagFinder.backgroundWatch.value && js.getPendingJob(TAGS_JOB) == null) scheduleTags(context)
    }

    fun scheduleApps(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!SpyStore.backgroundWatch.value) { js.cancel(APPS_JOB); return }
        val period = 6L * 60 * 60 * 1000
        val job = JobInfo.Builder(APPS_JOB, ComponentName(context, SpyWatchJob::class.java))
            .setPeriodic(period, 60L * 60 * 1000)
            .setPersisted(true)
            .setExtras(PersistableBundle().apply { putString("kind", "apps") })
            .build()
        try { js.schedule(job) } catch (e: Exception) {}
    }

    fun scheduleTags(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!TagFinder.backgroundWatch.value) { js.cancel(TAGS_JOB); return }
        val period = 15L * 60 * 1000
        val job = JobInfo.Builder(TAGS_JOB, ComponentName(context, SpyWatchJob::class.java))
            .setPeriodic(period, 5L * 60 * 1000)
            .setPersisted(true)
            .setExtras(PersistableBundle().apply { putString("kind", "tags") })
            .build()
        try { js.schedule(job) } catch (e: Exception) {}
    }

    /** Background app check. Alerts on anything new and worrying. */
    suspend fun checkApps(context: Context) {
        val report = SpyCheck.run(context)
        val changes = SpyCheck.diffAndSnapshot(report.apps)
        SpyStore.addChanges(changes)
        SpyStore.markChecked()

        val trusted = SpyStore.trusted.value
        val seen = SpyStore.raw().getStringSet("alerted", emptySet())!!.toMutableSet()
        val lines = mutableListOf<String>()
        report.stalkerware.filter { it.app.pkg !in trusted && "s:${it.app.pkg}" !in seen }.forEach {
            lines += "${it.app.label} matches known ${it.type} (${it.name})"
            seen += "s:${it.app.pkg}"
        }
        report.certs.filter { "c:${it.subject}" !in seen }.forEach {
            lines += "A security certificate was added: ${it.subject}"
            seen += "c:${it.subject}"
        }
        report.hidden.filter { it.pkg !in trusted && "h:${it.pkg}" !in seen }.forEach {
            lines += "${it.label} has no icon but can use: ${it.access.filter { a -> a.serious }.joinToString { a -> a.label.lowercase() }}"
            seen += "h:${it.pkg}"
        }
        changes.filter { c -> c.gained.any { g -> Access.entries.firstOrNull { it.label == g }?.serious == true } }.forEach {
            lines += if (it.newApp) "New app ${it.label} can use: ${it.gained.joinToString().lowercase()}"
            else "${it.label} can now use: ${it.gained.joinToString().lowercase()}"
        }
        SpyStore.raw().edit().putStringSet("alerted", seen).apply()
        if (lines.isNotEmpty()) notify(context, 7201, if (lines.size == 1) "Spy check: 1 thing to look at" else "Spy check: ${lines.size} things to look at", lines)
    }

    /** Background tag check, only when away from home Wi-Fi. */
    suspend fun checkTags(context: Context) {
        val home = Store.deviceWatch.value.homeGateway
        val gw = WifiSampler.gatewayIp(context)
        if (home.isNotEmpty() && gw == home) return
        if (!TagFinder.hasPermissions(context) || !TagFinder.bluetoothOn(context)) return
        val before = TagFinder.followers().map { it.id }.toSet()
        TagFinder.scan(context, 12_000, filtered = true)
        val fresh = TagFinder.followers().filter { it.id !in before }
        if (fresh.isNotEmpty()) {
            notify(
                context, 7202, "A tracker tag may be travelling with you",
                fresh.map { "${it.kind.label}, heard ${it.times} times" + (it.metres?.let { m -> " across ${m} m" } ?: "") } +
                    "Open Gatekeeper to find it.",
            )
        }
    }

    private fun notify(context: Context, id: Int, title: String, lines: List<String>) {
        if (!Alerts.canPost(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Spy check", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Spy apps, snooping certificates, new app access and tracker tags"
            }
        )
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_SPY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(lines.first())
            .setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
            .setColor(0xFFFF5C5C.toInt())
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        nm.notify(id, n)
    }
}

class SpyWatchJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val kind = params.extras.getString("kind") ?: "apps"
        running = scope.launch {
            try {
                if (kind == "tags") SpyWatch.checkTags(applicationContext) else SpyWatch.checkApps(applicationContext)
            } catch (e: Exception) {
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
