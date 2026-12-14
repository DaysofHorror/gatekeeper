package uk.co.bedroomcodestudios.gatekeeper.wifi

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uk.co.bedroomcodestudios.gatekeeper.R
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.ui.MainActivity
import uk.co.bedroomcodestudios.gatekeeper.watch.Alerts

/**
 * New device alerts. Every so often, while the phone is on the home Wi-Fi, Gatekeeper runs
 * the same scan as the Devices tab and posts a notification if something it has never seen
 * before has joined.
 *
 * Android hides other devices' hardware (MAC) addresses, so a device is recognised by its
 * network address and its name. Something only counts as new when both are unfamiliar,
 * which keeps false alarms down when the router hands out a different address.
 */
object DeviceWatch {
    private const val JOB_ID = 4711
    private const val CHANNEL = "new_devices"

    val intervals = listOf(30 to "Every 30 minutes", 60 to "Every hour", 180 to "Every 3 hours", 360 to "Every 6 hours")

    /** True if this device hasn't been seen before (by address or by name). */
    fun isNew(d: NetDevice, knownIps: Set<String>, knownNames: Set<String>): Boolean {
        if (d.isMe || d.kind == DeviceKind.ROUTER) return false
        if (d.ip in knownIps) return false
        val generic = d.name == d.kind.label
        return generic || d.name !in knownNames
    }

    fun remember(devices: List<NetDevice>) {
        Store.rememberDevices(
            keys = devices.map { it.key },
            ips = devices.map { it.ip },
            names = devices.filter { it.name != it.kind.label }.map { it.name },
        )
    }

    fun schedule(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        val s = Store.deviceWatch.value
        if (!s.enabled) {
            js.cancel(JOB_ID)
            return
        }
        val period = s.intervalMinutes.coerceAtLeast(15) * 60_000L
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, DeviceWatchJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED) // Wi-Fi only
            .setPeriodic(period, period / 3)
            .setPersisted(true) // survives a restart
            .build()
        try { js.schedule(job) } catch (e: Exception) {}
    }

    /** Schedules the job on app start only if it isn't already waiting (so the timer isn't reset). */
    fun ensureScheduled(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (Store.deviceWatch.value.enabled && js.getPendingJob(JOB_ID) == null) schedule(context)
    }

    /** Runs one scan; returns the devices that are new. */
    suspend fun check(context: Context): List<NetDevice> {
        val app = context.applicationContext
        val s = Store.deviceWatch.value
        val gateway = WifiSampler.gatewayIp(app) ?: return emptyList()
        // Only scan the home network, recognised by the router's address.
        if (s.homeGateway.isNotEmpty() && gateway != s.homeGateway) return emptyList()

        val devices = withTimeoutOrNull(60_000) { NetworkScanner.scan(app) { _, _, _ -> } } ?: return emptyList()
        if (devices.size <= 1) return emptyList() // scan didn't work (e.g. Wi-Fi asleep)
        val known = Store.knownIps.value
        val names = Store.knownNames.value
        val fresh = if (known.isEmpty()) emptyList() else devices.filter { isNew(it, known, names) }
        remember(devices)
        Store.markDeviceCheck(System.currentTimeMillis(), devices.size)
        if (fresh.isNotEmpty()) notify(app, fresh)
        return fresh
    }

    private fun notify(context: Context, fresh: List<NetDevice>) {
        if (!Alerts.canPost(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "New devices on your Wi-Fi", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Tells you when something new joins your home Wi-Fi"
            }
        )
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_DEVICES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 7101, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = if (fresh.size == 1) "New device on your Wi-Fi" else "${fresh.size} new devices on your Wi-Fi"
        val body = fresh.take(4).joinToString("\n") { "${it.name} · ${it.ip}" } +
            "\nIf you don't recognise it, change your Wi-Fi password."
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(fresh.first().let { "${it.name} · ${it.ip}" })
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setColor(0xFFFFB020.toInt())
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        nm.notify(7101, n)
    }
}

class DeviceWatchJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            try { DeviceWatch.check(applicationContext) } catch (e: Exception) {}
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
