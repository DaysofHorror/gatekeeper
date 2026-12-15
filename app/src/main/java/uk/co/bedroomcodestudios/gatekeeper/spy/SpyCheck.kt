package uk.co.bedroomcodestudios.gatekeeper.spy

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Things an app can be allowed to do that let it watch you. */
enum class Access(val label: String, val detail: String, val special: Boolean, val serious: Boolean) {
    ACCESSIBILITY("Reads your screen", "Accessibility access lets an app see everything on screen and what you type, and press buttons for you. Spy apps rely on this.", true, true),
    DEVICE_ADMIN("Device admin", "Can lock or wipe the phone and make itself hard to uninstall.", true, true),
    NOTIFICATIONS("Reads notifications", "Sees every notification: texts, emails, WhatsApp messages and codes.", true, true),
    USAGE("Sees app usage", "Knows which apps you open and for how long.", true, false),
    KEYBOARD("Your keyboard", "Your keyboard app sees everything you type, including passwords.", true, false),
    OVERLAY("Draws over apps", "Can put its own screens on top of other apps.", true, false),
    INSTALL("Installs apps", "Allowed to install other apps.", true, false),
    MIC("Microphone", "Can record audio.", false, true),
    CAMERA("Camera", "Can take photos and video.", false, true),
    LOCATION("Location", "Can see where you are.", false, false),
    LOCATION_ALWAYS("Location all the time", "Can see where you are even when you're not using it.", false, true),
    SMS("Text messages", "Can read your texts.", false, true),
    CALL_LOG("Call history", "Can read who you've called and who called you.", false, true),
    CONTACTS("Contacts", "Can read your contacts.", false, false),
}

data class AppAccess(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val hasIcon: Boolean,
    val installer: String?,
    val access: Set<Access>,
    val certSha1: List<String>,
) {
    val fromStore: Boolean get() = installer in storeInstallers
    companion object {
        val storeInstallers = setOf(
            "com.android.vending", "com.sec.android.app.samsungapps", "com.google.android.packageinstaller.store",
            "com.amazon.venezia", "com.huawei.appmarket", "org.fdroid.fdroid",
        )
    }
}

data class StalkerHit(val app: AppAccess, val name: String, val type: String, val byCertificate: Boolean)

data class UserCert(val subject: String, val issuer: String, val expires: Long)

enum class Level { DANGER, WARN, INFO, OK }

data class Finding(val level: Level, val title: String, val detail: String, val fixLabel: String? = null, val fix: Intent? = null)

data class SpyReport(
    val time: Long,
    val apps: List<AppAccess>,
    val stalkerware: List<StalkerHit>,
    val hidden: List<AppAccess>,
    val certs: List<UserCert>,
    val health: List<Finding>,
) {
    /** Apps with powerful access, most worrying first. Phone-maker apps last. */
    fun watchers(trusted: Set<String>): List<AppAccess> = apps
        .filter { a -> a.access.any { it.special && it != Access.INSTALL && it != Access.OVERLAY } }
        .sortedWith(compareBy<AppAccess>({ it.system }, { it.pkg in trusted }, { -it.access.count { x -> x.serious } }, { it.label.lowercase() }))

    fun sideloaded(): List<AppAccess> = apps.filter { !it.system && !it.fromStore }

    fun overall(trusted: Set<String>): Level = when {
        stalkerware.any { it.type == "stalkerware" && it.app.pkg !in trusted } -> Level.DANGER
        certs.isNotEmpty() -> Level.DANGER
        hidden.any { it.pkg !in trusted && (Access.ACCESSIBILITY in it.access || Access.DEVICE_ADMIN in it.access) } -> Level.DANGER
        health.any { it.level == Level.DANGER } -> Level.DANGER
        stalkerware.any { it.app.pkg !in trusted } -> Level.WARN
        hidden.any { it.pkg !in trusted } -> Level.WARN
        watchers(trusted).any { !it.system && it.pkg !in trusted && Access.ACCESSIBILITY in it.access } -> Level.WARN
        health.any { it.level == Level.WARN } -> Level.WARN
        else -> Level.OK
    }
}

/**
 * Spy check: looks for the ways someone could watch you through your phone.
 * Everything runs on the phone; nothing is sent anywhere.
 */
object SpyCheck {
    private var stalkerPkgs: Map<String, Pair<String, String>> = emptyMap()
    private var stalkerCerts: Map<String, Pair<String, String>> = emptyMap()

    private fun loadList(context: Context) {
        if (stalkerPkgs.isNotEmpty()) return
        val pk = HashMap<String, Pair<String, String>>()
        val ce = HashMap<String, Pair<String, String>>()
        try {
            context.assets.open("stalkerware.txt").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    if (l.startsWith("#")) return@forEach
                    val p = l.split('|')
                    if (p.size < 4) return@forEach
                    if (p[0] == "pkg") pk[p[1]] = p[2] to p[3] else if (p[0] == "cert") ce[p[1].uppercase()] = p[2] to p[3]
                }
            }
        } catch (e: Exception) {
        }
        stalkerPkgs = pk
        stalkerCerts = ce
    }

    val listSize: Int get() = stalkerPkgs.size

    suspend fun run(context: Context): SpyReport = withContext(Dispatchers.IO) {
        loadList(context)
        val apps = collectApps(context)
        val stalker = apps.mapNotNull { a ->
            stalkerPkgs[a.pkg]?.let { return@mapNotNull StalkerHit(a, it.first, it.second, false) }
            a.certSha1.firstNotNullOfOrNull { stalkerCerts[it] }?.let { StalkerHit(a, it.first, it.second, true) }
        }
        val hidden = apps.filter { a ->
            !a.system && !a.hasIcon && a.access.any { it.serious || it == Access.USAGE } &&
                stalker.none { it.app.pkg == a.pkg }
        }
        SpyReport(System.currentTimeMillis(), apps, stalker, hidden, userCerts(), health(context, apps))
    }

    // ---------------------------------------------------------- App access

    @Suppress("DEPRECATION")
    fun collectApps(context: Context): List<AppAccess> {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
        val pkgs: List<PackageInfo> = try { pm.getInstalledPackages(flags) } catch (e: Exception) {
            try { pm.getInstalledPackages(PackageManager.GET_PERMISSIONS) } catch (e2: Exception) { emptyList() }
        }

        val a11y = try {
            context.getSystemService(AccessibilityManager::class.java)
                ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.mapNotNull { it.resolveInfo?.serviceInfo?.packageName }?.toSet() ?: emptySet()
        } catch (e: Exception) { emptySet() }
        val listeners = try { NotificationManagerCompat.getEnabledListenerPackages(context) } catch (e: Exception) { emptySet() }
        val admins = try {
            context.getSystemService(DevicePolicyManager::class.java)?.activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
        } catch (e: Exception) { emptySet() }
        val keyboard = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        } catch (e: Exception) { null }
        val ops = context.getSystemService(AppOpsManager::class.java)

        fun opAllowed(op: String, uid: Int, pkg: String): Boolean = try {
            ops?.unsafeCheckOpNoThrow(op, uid, pkg) == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) { false }

        return pkgs.mapNotNull { p ->
            val ai = p.applicationInfo ?: return@mapNotNull null
            val pkg = p.packageName
            if (pkg == context.packageName) return@mapNotNull null
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val requested = p.requestedPermissions ?: emptyArray()
            val rflags = p.requestedPermissionsFlags ?: IntArray(0)
            fun granted(perm: String): Boolean {
                val i = requested.indexOf(perm)
                return i >= 0 && i < rflags.size && (rflags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            }
            val acc = mutableSetOf<Access>()
            if (pkg in a11y) acc += Access.ACCESSIBILITY
            if (pkg in listeners) acc += Access.NOTIFICATIONS
            if (pkg in admins) acc += Access.DEVICE_ADMIN
            if (pkg == keyboard) acc += Access.KEYBOARD
            if (Manifest.permission.PACKAGE_USAGE_STATS in requested && opAllowed(AppOpsManager.OPSTR_GET_USAGE_STATS, ai.uid, pkg)) acc += Access.USAGE
            if (!system && Manifest.permission.SYSTEM_ALERT_WINDOW in requested && opAllowed("android:system_alert_window", ai.uid, pkg)) acc += Access.OVERLAY
            if (!system && Manifest.permission.REQUEST_INSTALL_PACKAGES in requested && opAllowed("android:request_install_packages", ai.uid, pkg)) acc += Access.INSTALL
            if (granted(Manifest.permission.RECORD_AUDIO)) acc += Access.MIC
            if (granted(Manifest.permission.CAMERA)) acc += Access.CAMERA
            if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) acc += Access.LOCATION
            if (granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) acc += Access.LOCATION_ALWAYS
            if (granted(Manifest.permission.READ_SMS) || granted(Manifest.permission.RECEIVE_SMS)) acc += Access.SMS
            if (granted(Manifest.permission.READ_CALL_LOG)) acc += Access.CALL_LOG
            if (granted(Manifest.permission.READ_CONTACTS)) acc += Access.CONTACTS

            val installer = try {
                if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)
            } catch (e: Exception) { null }
            val label = try { pm.getApplicationLabel(ai).toString() } catch (e: Exception) { pkg }
            val hasIcon = try { pm.getLaunchIntentForPackage(pkg) != null } catch (e: Exception) { true }
            val certs = try {
                val si = p.signingInfo
                val sigs: Array<android.content.pm.Signature>? =
                    if (si == null) null else if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
                (sigs ?: emptyArray<android.content.pm.Signature>()).map { sha1(it.toByteArray()) }
            } catch (e: Exception) { emptyList() }
            AppAccess(pkg, label, system, hasIcon, installer, acc, certs)
        }
    }

    private fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02X".format(it) }

    // ---------------------------------------------------------- Certificates

    /** Certificates someone added by hand. These can let them read encrypted traffic. */
    fun userCerts(): List<UserCert> = try {
        val ks = KeyStore.getInstance("AndroidCAStore")
        ks.load(null)
        ks.aliases().toList().filter { it.startsWith("user:") }.mapNotNull { alias ->
            val c = ks.getCertificate(alias) as? X509Certificate ?: return@mapNotNull null
            UserCert(cn(c.subjectX500Principal.name), cn(c.issuerX500Principal.name), c.notAfter.time)
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun cn(dn: String): String =
        dn.split(',').map { it.trim() }.firstOrNull { it.startsWith("CN=") }?.removePrefix("CN=") ?: dn

    fun certSettingsIntents(): List<Intent> = listOf(
        Intent("com.android.settings.TRUSTED_CREDENTIALS_USER"),
        Intent("com.android.settings.TRUSTED_CREDENTIALS"),
        Intent(Settings.ACTION_SECURITY_SETTINGS),
    )

    // ---------------------------------------------------------- Phone health

    private fun health(context: Context, apps: List<AppAccess>): List<Finding> {
        val cr = context.contentResolver
        val out = mutableListOf<Finding>()

        val secure = try { context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure ?: true } catch (e: Exception) { true }
        out += if (!secure) Finding(Level.DANGER, "No screen lock", "Anyone who picks up your phone can install spy apps in seconds. Set a PIN, pattern or fingerprint.", "Set screen lock", Intent(Settings.ACTION_SECURITY_SETTINGS))
        else Finding(Level.OK, "Screen lock is on", "Someone would need your PIN or fingerprint to get in.")

        val adb = try { Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1 } catch (e: Exception) { false }
        val wifiAdb = try { Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1 } catch (e: Exception) { false }
        val dev = try { Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 } catch (e: Exception) { false }
        when {
            wifiAdb -> out += Finding(Level.DANGER, "Wireless debugging is on", "A computer on your Wi-Fi could control this phone. Turn it off unless you're using it right now.", "Developer options", Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            adb -> out += Finding(Level.WARN, "USB debugging is on", "A computer plugged into the phone can install apps and read data. Turn it off when you're not developing.", "Developer options", Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            dev -> out += Finding(Level.INFO, "Developer options are on", "Harmless by itself, and debugging is off. Fine if you turned it on yourself.")
            else -> out += Finding(Level.OK, "Debugging is off", "No computer can take control over USB or Wi-Fi.")
        }

        val patch = try { LocalDate.parse(Build.VERSION.SECURITY_PATCH) } catch (e: Exception) { null }
        if (patch != null) {
            val days = ChronoUnit.DAYS.between(patch, LocalDate.now())
            val shown = "${patch.dayOfMonth}/${patch.monthValue}/${patch.year % 100}"
            out += when {
                days > 180 -> Finding(Level.DANGER, "Security patch is old ($shown)", "Over 6 months without fixes. Check Settings → Software update.", "Open settings", Intent(Settings.ACTION_SETTINGS))
                days > 90 -> Finding(Level.WARN, "Security patch is $days days old ($shown)", "There may be an update waiting. Check Settings → Software update.", "Open settings", Intent(Settings.ACTION_SETTINGS))
                else -> Finding(Level.OK, "Security patch is recent ($shown)", "Your phone has up-to-date security fixes.")
            }
        }

        val installers = apps.filter { Access.INSTALL in it.access && !it.system }
        out += if (installers.isNotEmpty()) Finding(
            Level.INFO, "${installers.size} app${if (installers.size > 1) "s" else ""} can install other apps",
            installers.joinToString { it.label } + ". Fine for browsers and file managers you use to install APKs; switch it off for anything else.",
            "Review", Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
        ) else Finding(Level.OK, "No apps can install other apps", "Nothing can quietly add apps behind your back.")

        val sideloaded = apps.count { !it.system && !it.fromStore }
        if (sideloaded > 0) out += Finding(
            Level.INFO, "$sideloaded app${if (sideloaded > 1) "s" else ""} from outside an app store",
            "Includes your own apps. Spy apps are always installed this way, so check the list for anything you don't recognise.",
        )
        return out
    }

    // ---------------------------------------------------------- Changes since last time

    /** Compares app access with the last snapshot. The first run just records what's normal. */
    fun diffAndSnapshot(apps: List<AppAccess>): List<PermChange> {
        val prefs = SpyStore.raw()
        val old = try { JSONObject(prefs.getString("snap", "") ?: "") } catch (e: Exception) { null }
        val now = System.currentTimeMillis()
        val trusted = SpyStore.trusted.value
        val changes = mutableListOf<PermChange>()
        if (old != null) {
            apps.filter { !it.system && it.pkg !in trusted }.forEach { a ->
                val watched = a.access.filter { it.serious || it.special }.filter { it != Access.KEYBOARD }
                val prev = old.optJSONArray(a.pkg)
                if (prev == null) {
                    if (watched.isNotEmpty()) changes += PermChange(now, a.pkg, a.label, true, watched.map { it.label })
                } else {
                    val had = (0 until prev.length()).map { prev.optString(it) }.toSet()
                    val gained = watched.filter { it.name !in had }
                    if (gained.isNotEmpty()) changes += PermChange(now, a.pkg, a.label, false, gained.map { it.label })
                }
            }
        }
        val snap = JSONObject()
        apps.forEach { a -> snap.put(a.pkg, JSONArray(a.access.map { it.name })) }
        prefs.edit().putString("snap", snap.toString()).apply()
        return changes
    }

    // ---------------------------------------------------------- Shortcuts to settings

    fun appDetails(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    fun uninstall(pkg: String) = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))

    fun settingsFor(access: Access, pkg: String): Intent = when (access) {
        Access.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        Access.NOTIFICATIONS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        Access.USAGE -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        Access.KEYBOARD -> Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        Access.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg"))
        Access.INSTALL -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$pkg"))
        Access.DEVICE_ADMIN -> Intent(Settings.ACTION_SECURITY_SETTINGS)
        else -> appDetails(pkg)
    }

    /** Tries each screen in turn (phone makers move some of them). */
    fun open(context: Context, vararg intents: Intent) {
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
            }
        }
    }
}
