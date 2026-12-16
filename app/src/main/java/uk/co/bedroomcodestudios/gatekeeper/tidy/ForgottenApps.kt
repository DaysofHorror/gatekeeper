package uk.co.bedroomcodestudios.gatekeeper.tidy

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyStore

data class AppAge(
    val pkg: String,
    val label: String,
    val installed: Long,
    val updated: Long,          // when this version was installed on the phone
    val lastUsed: Long?,        // null = no record of being opened
    val targetSdk: Int,
    val bytes: Long?,
    val fromStore: Boolean,
) {
    val unusedDays: Int? get() = lastUsed?.let { ((System.currentTimeMillis() - it) / DAY).toInt() }
    val installedDays: Int get() = ((System.currentTimeMillis() - installed) / DAY).toInt()
    val updatedDays: Int get() = ((System.currentTimeMillis() - updated) / DAY).toInt()

    /** Not opened for 3 months (and been installed at least that long). */
    val unused: Boolean get() = installedDays >= 90 && (lastUsed == null || unusedDays!! >= 90)

    /**
     * Built for Android 10 or older, or not updated for 2 years. Old apps miss newer Android
     * protections, and an app the developer has abandoned won't get security fixes.
     */
    val outdated: Boolean get() = targetSdk < 30 || updatedDays >= 730

    companion object { const val DAY = 24L * 60 * 60 * 1000 }
}

/** Finds apps you've stopped using, and apps that look abandoned by their developer. */
object ForgottenApps {
    val apps = MutableStateFlow<List<AppAge>>(emptyList())
    val kept = MutableStateFlow<Set<String>>(emptySet())
    val lastScan = MutableStateFlow(0L)

    fun init() {
        kept.value = SpyStore.raw().getStringSet("tidyKeep", emptySet())!!.toSet()
    }

    fun setKept(pkg: String, keep: Boolean) {
        kept.update { if (keep) it + pkg else it - pkg }
        SpyStore.raw().edit().putStringSet("tidyKeep", kept.value).apply()
    }

    @Suppress("DEPRECATION")
    suspend fun scan(context: Context) = withContext(Dispatchers.IO) {
        init()
        val pm = context.packageManager
        val now = System.currentTimeMillis()

        // Most recent time each app was opened, from Android's usage history (kept for about a year or two).
        val lastUsed = HashMap<String, Long>()
        try {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            for (interval in listOf(UsageStatsManager.INTERVAL_YEARLY, UsageStatsManager.INTERVAL_MONTHLY, UsageStatsManager.INTERVAL_DAILY)) {
                usm?.queryUsageStats(interval, now - 3L * 365 * AppAge.DAY, now)?.forEach { u ->
                    val t = maxOf(u.lastTimeUsed, if (Build.VERSION.SDK_INT >= 29) u.lastTimeVisible else 0L)
                    if (u.totalTimeInForeground > 0 || (Build.VERSION.SDK_INT >= 29 && u.totalTimeVisible > 0)) {
                        if (t > (lastUsed[u.packageName] ?: 0L)) lastUsed[u.packageName] = t
                    }
                }
            }
        } catch (e: Exception) {
        }

        val storage = try { context.getSystemService(StorageStatsManager::class.java) } catch (e: Exception) { null }
        val stores = setOf("com.android.vending", "com.sec.android.app.samsungapps", "com.amazon.venezia")

        val list = pm.getInstalledPackages(0).mapNotNull { p ->
            val ai = p.applicationInfo ?: return@mapNotNull null
            if (p.packageName == context.packageName) return@mapNotNull null
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (system) return@mapNotNull null
            // Only apps you can open from the app drawer.
            if (pm.getLaunchIntentForPackage(p.packageName) == null) return@mapNotNull null
            val bytes = try {
                storage?.queryStatsForPackage(StorageManager.UUID_DEFAULT, p.packageName, Process.myUserHandle())
                    ?.let { it.appBytes + it.dataBytes + it.cacheBytes }
            } catch (e: Exception) { null }
            val installer = try {
                if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(p.packageName).installingPackageName else pm.getInstallerPackageName(p.packageName)
            } catch (e: Exception) { null }
            AppAge(
                pkg = p.packageName,
                label = try { pm.getApplicationLabel(ai).toString() } catch (e: Exception) { p.packageName },
                installed = p.firstInstallTime,
                updated = p.lastUpdateTime,
                lastUsed = lastUsed[p.packageName],
                targetSdk = ai.targetSdkVersion,
                bytes = bytes,
                fromStore = installer in stores,
            )
        }
        apps.value = list
        lastScan.value = now
    }

    fun ago(days: Int): String = when {
        days <= 0 -> "today"
        days == 1 -> "yesterday"
        days < 14 -> "$days days ago"
        days < 60 -> "${days / 7} weeks ago"
        days < 365 -> "${days / 30} months ago"
        days < 730 -> "over a year ago"
        else -> "${days / 365} years ago"
    }

    fun androidName(sdk: Int): String = when {
        sdk >= 35 -> "Android 15"
        sdk >= 34 -> "Android 14"
        sdk >= 33 -> "Android 13"
        sdk >= 31 -> "Android 12"
        sdk >= 30 -> "Android 11"
        sdk >= 29 -> "Android 10"
        sdk >= 28 -> "Android 9"
        sdk >= 26 -> "Android 8"
        sdk >= 24 -> "Android 7"
        else -> "Android 6 or older"
    }

    fun size(bytes: Long?): String = when {
        bytes == null -> ""
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
        bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
        else -> "${bytes / 1000} KB"
    }
}
