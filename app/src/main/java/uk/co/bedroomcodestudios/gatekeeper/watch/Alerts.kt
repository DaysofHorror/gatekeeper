package uk.co.bedroomcodestudios.gatekeeper.watch

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import uk.co.bedroomcodestudios.gatekeeper.R
import uk.co.bedroomcodestudios.gatekeeper.ui.MainActivity

object Alerts {
    const val CHANNEL = "scam_warnings"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, "Scam warnings", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Pops up when a new text or email looks like a scam"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(context: Context, id: Int, heading: String, body: String, fullText: String) {
        if (!canPost(context)) return
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_CHECK)
            .putExtra(MainActivity.EXTRA_CHECK_TEXT, fullText)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(heading)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setColor(0xFFFF5C5C.toInt())
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(id, notification)
    }

    private const val REPORT_CHANNEL = "weekly_report"

    fun showWeeklyReport(context: Context) {
        if (!canPost(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(REPORT_CHANNEL, "Weekly report", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Your Sunday privacy report card"
            }
        )
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_REPORT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 7001, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(context, REPORT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Your weekly privacy report is ready")
            .setContentText("See who tried to track you this week, and your nosiest apps.")
            .setColor(0xFFF2B544.toInt())
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        nm.notify(7001, n)
    }
}
