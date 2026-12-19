package uk.co.bedroomcodestudios.gatekeeper.ui

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Wifi
import androidx.core.app.NotificationManagerCompat
import uk.co.bedroomcodestudios.gatekeeper.net.Community
import uk.co.bedroomcodestudios.gatekeeper.watch.GuardListenerService
import uk.co.bedroomcodestudios.gatekeeper.watch.SensorWatch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import uk.co.bedroomcodestudios.gatekeeper.vpn.ShieldVpnService

/** Turning the guards on and off. */
object Guards {
    fun callGuardOn(context: Context): Boolean {
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    }

    fun callGuardIntent(context: Context): Intent? {
        val rm = context.getSystemService(RoleManager::class.java) ?: return null
        if (!rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) return null
        return rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
    }

    /** Returns the system "allow VPN" prompt if it's needed first, or null if we can start now. */
    fun firewallPermissionIntent(context: Context): Intent? = VpnService.prepare(context)

    fun startFirewall(context: Context) {
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_START))
    }

    /** Rebuilds the firewall so a changed "never filter" list takes effect. */
    fun restartFirewall(context: Context) {
        if (!uk.co.bedroomcodestudios.gatekeeper.data.Store.vpnRunning.value) return
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_RESTART))
    }

    fun stopFirewall(context: Context) {
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
    }

    /** Message watch needs "notification access". */
    fun watchOn(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun watchSettingsIntent(context: Context): Intent {
        val component = ComponentName(context, GuardListenerService::class.java).flattenToString()
        return Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
            .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", component)
    }

    fun watchListIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun usageAccessOn(context: Context): Boolean = SensorWatch.hasUsageAccess(context)

    fun usageAccessIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    fun appInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
}

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Home", Icons.Outlined.Shield),
    Tab("Calls", Icons.Outlined.Phone),
    Tab("Check", Icons.Outlined.Search),
    Tab("Trackers", Icons.Outlined.VisibilityOff),
    Tab("Privacy", Icons.Outlined.Lock),
    Tab("Wi-Fi", Icons.Outlined.Wifi),
)

class MainActivity : ComponentActivity() {

    companion object {
        const val ACTION_CHECK = "uk.co.bedroomcodestudios.gatekeeper.CHECK"
        const val EXTRA_CHECK_TEXT = "check_text"
        const val ACTION_REPORT = "uk.co.bedroomcodestudios.gatekeeper.REPORT"
        const val ACTION_DEVICES = "uk.co.bedroomcodestudios.gatekeeper.DEVICES"
        const val ACTION_SPY = "uk.co.bedroomcodestudios.gatekeeper.SPY"
    }

    private val currentTab = mutableIntStateOf(0)
    private val sharedText = mutableStateOf<String?>(null)
    private val resumeTick = mutableIntStateOf(0)
    private val showReport = mutableStateOf(false)
    private val wifiView = mutableIntStateOf(0)
    private val showSpy = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        Community.sync()
        setContent {
            GatekeeperTheme {
                AppRoot(currentTab, sharedText, resumeTick.intValue, showReport, wifiView, showSpy)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == ACTION_SPY) {
            currentTab.intValue = 4
            showSpy.value = true
            return
        }
        if (intent?.action == ACTION_DEVICES) {
            currentTab.intValue = 5
            wifiView.intValue = 2
            return
        }
        if (intent?.action == ACTION_REPORT) {
            currentTab.intValue = 0
            showReport.value = true
            return
        }
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> {
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                val body = intent.getStringExtra(Intent.EXTRA_TEXT)
                listOfNotNull(subject, body).joinToString("\n").ifBlank { null }
            }
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            ACTION_CHECK -> intent.getStringExtra(EXTRA_CHECK_TEXT)
            else -> null
        }
        if (text != null) {
            sharedText.value = text
            currentTab.intValue = 2
        }
    }
}

@Composable
private fun AppRoot(tab: MutableIntState, shared: MutableState<String?>, resumeTick: Int, showReport: MutableState<Boolean>, wifiView: MutableIntState, showSpy: MutableState<Boolean>) {
    Scaffold(
        containerColor = GK.Night,
        bottomBar = {
            NavigationBar(containerColor = GK.Panel) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab.intValue == i,
                        onClick = { tab.intValue = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label, maxLines = 1, fontSize = 11.sp) },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = GK.Night,
                            selectedTextColor = GK.Gold,
                            indicatorColor = GK.Gold,
                            unselectedIconColor = GK.Muted,
                            unselectedTextColor = GK.Muted,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            Crossfade(targetState = tab.intValue, animationSpec = tween(280), label = "tabs") { current ->
                when (current) {
                    0 -> HomeScreen(resumeTick, showReport) { tab.intValue = it }
                    1 -> CallsScreen(resumeTick)
                    2 -> CheckScreen(shared)
                    3 -> TrackersScreen()
                    4 -> PrivacyScreen(resumeTick, showSpy)
                    else -> WifiScreen(wifiView)
                }
            }
        }
    }
}
