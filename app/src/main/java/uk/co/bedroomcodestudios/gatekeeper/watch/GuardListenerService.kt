package uk.co.bedroomcodestudios.gatekeeper.watch

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import uk.co.bedroomcodestudios.gatekeeper.check.Level
import uk.co.bedroomcodestudios.gatekeeper.check.ScamAnalyzer
import uk.co.bedroomcodestudios.gatekeeper.data.Alert
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.net.Community

/**
 * Message watch. Android lets this service see new notifications (once you grant notification
 * access). When a text or email notification arrives, Gatekeeper runs the scam checker on it
 * and pops up a warning if it looks dodgy. Nothing is sent anywhere.
 * It also hosts the microphone & camera log, because this service stays running in the background.
 */
class GuardListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: GuardListenerService? = null
            private set
    }

    private var sensors: SensorWatch? = null
    private val recent = LinkedHashSet<Int>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        Store.watchConnected.value = true
        Alerts.ensureChannel(this)
        sensors = SensorWatch(this).also { if (Store.watchSettings.value.logSensors) it.start() }
        Community.sync()
    }

    override fun onListenerDisconnected() {
        instance = null
        Store.watchConnected.value = false
        sensors?.stop()
        sensors = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        instance = null
        sensors?.stop()
        sensors = null
        Store.watchConnected.value = false
        super.onDestroy()
    }

    /** Called by the Privacy screen when the mic & camera setting is switched. */
    fun refreshSensors() {
        val s = sensors ?: return
        if (Store.watchSettings.value.logSensors) s.start() else s.stop()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val source = Sources.of(sbn.packageName) ?: return
        val settings = Store.watchSettings.value
        if (source.kind == SourceKind.TEXT && !settings.watchTexts) return
        if (source.kind == SourceKind.EMAIL && !settings.watchEmails) return

        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val text = big ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val body = listOf(text, if (source.kind == SourceKind.EMAIL) sub else "")
            .filter { it.isNotBlank() }
            .joinToString("\n")
        if (body.isBlank()) return

        val combined = "$title\n$body".trim()
        val fingerprint = (sbn.packageName + combined).hashCode()
        synchronized(recent) {
            if (!recent.add(fingerprint)) return
            if (recent.size > 300) recent.remove(recent.first())
        }

        val verdict = ScamAnalyzer.analyse(combined, sender = title)
        if (verdict.level == Level.LOW) return

        val top = verdict.findings.firstOrNull()?.title ?: "Warning signs found"
        Store.addAlert(
            Alert(
                time = System.currentTimeMillis(),
                source = source.name,
                title = title,
                text = combined,
                level = verdict.level.name,
                score = verdict.score,
                reason = top,
            )
        )
        val heading = if (verdict.level == Level.DANGER) "⚠ Likely scam in ${source.name}" else "Suspicious message in ${source.name}"
        val who = if (title.isNotBlank()) "From $title: " else ""
        Alerts.show(
            context = this,
            id = fingerprint,
            heading = heading,
            body = "$who$top. Don't tap any links. Tap here to see why.",
            fullText = combined,
        )
    }
}
