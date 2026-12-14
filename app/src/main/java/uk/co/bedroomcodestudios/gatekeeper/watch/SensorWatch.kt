package uk.co.bedroomcodestudios.gatekeeper.watch

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import uk.co.bedroomcodestudios.gatekeeper.data.Store

/**
 * Notices when the microphone or a camera is switched on and off, and notes which app was on
 * screen at the time (or that the screen was off). Android doesn't tell ordinary apps exactly which
 * app is recording, so the on-screen app is a strong clue rather than proof.
 */
class SensorWatch(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)

    private var micEventId: Long? = null
    private var cameraEventId: Long? = null
    private val camerasInUse = mutableSetOf<String>()
    private var running = false

    private val micCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            val active = !configs.isNullOrEmpty()
            val open = micEventId
            if (active && open == null) {
                micEventId = Store.sensorStart("Microphone", foregroundApp(), screenOn())
            } else if (!active && open != null) {
                Store.sensorEnd(open)
                micEventId = null
            }
        }
    }

    private val cameraCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            val wasEmpty = camerasInUse.isEmpty()
            camerasInUse.add(cameraId)
            if (wasEmpty && cameraEventId == null) {
                cameraEventId = Store.sensorStart("Camera", foregroundApp(), screenOn())
            }
        }

        override fun onCameraAvailable(cameraId: String) {
            camerasInUse.remove(cameraId)
            val open = cameraEventId
            if (camerasInUse.isEmpty() && open != null) {
                Store.sensorEnd(open)
                cameraEventId = null
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        Store.closeOpenSensors()
        try { audio?.registerAudioRecordingCallback(micCallback, handler) } catch (e: Exception) {}
        try { cameras?.registerAvailabilityCallback(cameraCallback, handler) } catch (e: Exception) {}
    }

    fun stop() {
        if (!running) return
        running = false
        try { audio?.unregisterAudioRecordingCallback(micCallback) } catch (e: Exception) {}
        try { cameras?.unregisterAvailabilityCallback(cameraCallback) } catch (e: Exception) {}
        micEventId?.let { Store.sensorEnd(it) }
        cameraEventId?.let { Store.sensorEnd(it) }
        micEventId = null
        cameraEventId = null
        camerasInUse.clear()
    }

    private fun screenOn(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true

    private fun foregroundApp(): String {
        if (!hasUsageAccess(context)) return "Unknown (allow usage access)"
        return try {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return "Unknown"
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 6 * 60 * 60 * 1000L, now)
            val e = UsageEvents.Event()
            var last: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
            }
            if (last == null) "Unknown" else label(last)
        } catch (e: Exception) {
            "Unknown"
        }
    }

    private fun label(pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    companion object {
        fun hasUsageAccess(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
