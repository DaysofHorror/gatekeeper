package uk.co.bedroomcodestudios.gatekeeper.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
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

    fun stopFirewall(context: Context) {
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Home", Icons.Outlined.Shield),
    Tab("Calls", Icons.Outlined.Phone),
    Tab("Check", Icons.Outlined.Search),
    Tab("Trackers", Icons.Outlined.VisibilityOff),
)

class MainActivity : ComponentActivity() {

    private val currentTab = mutableIntStateOf(0)
    private val sharedText = mutableStateOf<String?>(null)
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            GatekeeperTheme {
                AppRoot(currentTab, sharedText, resumeTick.intValue)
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
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> {
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                val body = intent.getStringExtra(Intent.EXTRA_TEXT)
                listOfNotNull(subject, body).joinToString("\n").ifBlank { null }
            }
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        if (text != null) {
            sharedText.value = text
            currentTab.intValue = 2
        }
    }
}

@Composable
private fun AppRoot(tab: MutableIntState, shared: MutableState<String?>, resumeTick: Int) {
    Scaffold(
        containerColor = GK.Night,
        bottomBar = {
            NavigationBar(containerColor = GK.Panel) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab.intValue == i,
                        onClick = { tab.intValue = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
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
            when (tab.intValue) {
                0 -> HomeScreen(resumeTick) { tab.intValue = it }
                1 -> CallsScreen(resumeTick)
                2 -> CheckScreen(shared)
                else -> TrackersScreen()
            }
        }
    }
}
