package uk.co.bedroomcodestudios.gatekeeper.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.data.Store

@Composable
fun HomeScreen(resumeTick: Int, showReport: MutableState<Boolean>, goTo: (Int) -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val callGuardOn = remember(resumeTick, refresh) { Guards.callGuardOn(context) }
    val watchOn = remember(resumeTick, refresh) { Guards.watchOn(context) }
    val firewallRunning by Store.vpnRunning.collectAsState()
    val firewallPaused by Store.vpnPaused.collectAsState()
    val firewallOn = firewallRunning || firewallPaused
    val callLog by Store.callLog.collectAsState()
    val trackersToday by Store.trackersToday.collectAsState()
    val trackersAllTime by Store.trackersAllTime.collectAsState()
    val alerts by Store.alerts.collectAsState()
    val statsVersion by Stats.version.collectAsState()
    val weekBlocked = remember(statsVersion) { Stats.blockedTotal(7) }
    val weekDaily = remember(statsVersion) { Stats.dailyBlocked(7) }

    val callsBlockedToday = callLog.count { it.blocked && Store.isToday(it.time) }
    val trackersBlockedToday = trackersToday.values.sum()
    val warningsToday = alerts.count { Store.isToday(it.time) }

    val callLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) Guards.startFirewall(context)
    }

    val guardsOn = listOf(callGuardOn, firewallOn, watchOn).count { it }
    val (statusText, targetColor, targetBg) = when (guardsOn) {
        3 -> Triple("Fully protected", GK.Safe, GK.SafeDeep)
        0 -> Triple("Not protected yet", GK.Danger, GK.DangerDeep)
        else -> Triple("Partly protected", GK.Caution, GK.CautionDeep)
    }
    val statusColor by animateColorAsState(targetColor, tween(700), label = "statusColor")
    val statusBg by animateColorAsState(targetBg, tween(700), label = "statusBg")

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        ScreenTitle("Gatekeeper", "Scam & Tracker Shield · v${uk.co.bedroomcodestudios.gatekeeper.BuildConfig.VERSION_NAME} (build ${uk.co.bedroomcodestudios.gatekeeper.BuildConfig.BUILD_NUMBER})")

        // Status hero
        Column(
            Modifier
                .fillMaxWidth()
                .background(GK.Panel, RoundedCornerShape(24.dp))
                .border(1.dp, GK.Line, RoundedCornerShape(24.dp))
                .padding(vertical = 20.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PulseRings(active = guardsOn > 0, color = statusColor, size = 150.dp) {
                Box(
                    Modifier
                        .size(96.dp)
                        .background(statusBg, CircleShape)
                        .border(3.dp, statusColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Shield, null, tint = statusColor, modifier = Modifier.size(48.dp))
                }
            }
            Text(statusText, color = statusColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("$guardsOn of 3 guards switched on", color = GK.Muted, fontSize = 14.sp)
        }

        SectionLabel("Today")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Calls blocked", callsBlockedToday, Modifier.weight(1f))
            StatTile("Trackers blocked", trackersBlockedToday, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Scam warnings", warningsToday, Modifier.weight(1f))
            StatTile("Trackers all time", trackersAllTime.toInt(), Modifier.weight(1f))
        }

        SectionLabel("This week")
        Reveal(0) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(GK.Card, RoundedCornerShape(18.dp))
                    .clickable { showReport.value = true }
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Your weekly report", color = GK.Text, fontWeight = FontWeight.SemiBold)
                        Text("$weekBlocked tracking attempts blocked in 7 days", color = GK.Muted, fontSize = 13.sp)
                    }
                    Text("View ›", color = GK.Gold, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                key(statsVersion) { DayBars(weekDaily) }
            }
        }

        SectionLabel("Guards")
        Reveal(0) {
            GuardCard(
                icon = Icons.Outlined.Phone,
                title = "Call guard",
                detail = if (callGuardOn) "Screening calls from numbers not in your contacts"
                else "Set Gatekeeper as your caller ID & spam app to block scam calls",
                on = callGuardOn,
                action = if (callGuardOn) "Settings" else "Turn on",
            ) {
                if (callGuardOn) goTo(1) else Guards.callGuardIntent(context)?.let { callLauncher.launch(it) }
            }
        }
        Reveal(1) {
            GuardCard(
                icon = Icons.Outlined.Email,
                title = "Message watch",
                detail = if (watchOn) "Checking new texts and emails for scams as they arrive"
                else "Warns you the moment a scam text or email arrives",
                on = watchOn,
                action = if (watchOn) "Settings" else "Turn on",
            ) { goTo(4) }
        }
        Reveal(2) {
            GuardCard(
                icon = Icons.Outlined.VisibilityOff,
                title = "Tracker firewall",
                detail = if (firewallPaused) "Paused while you're in the car"
                else if (firewallOn) "Blocking tracking and ad servers in every app"
                else "Stop apps quietly reporting what you do to advertisers",
                on = firewallOn,
                action = if (firewallOn) "Turn off" else "Turn on",
            ) {
                if (firewallOn) {
                    Guards.stopFirewall(context)
                } else {
                    val ask = Guards.firewallPermissionIntent(context)
                    if (ask != null) vpnLauncher.launch(ask) else Guards.startFirewall(context)
                }
            }
        }
        Reveal(3) {
            GuardCard(
                icon = Icons.Outlined.Search,
                title = "Scam checker",
                detail = "Share any text, email or link to Gatekeeper, or paste it here",
                on = true,
                action = "Check",
            ) { goTo(2) }
        }

        if (trackersToday.isNotEmpty()) {
            SectionLabel("Nosiest apps today")
            Panel {
                trackersToday.entries.sortedByDescending { it.value }.take(5).forEachIndexed { i, (app, count) ->
                    Reveal(i) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(app, color = GK.Text, modifier = Modifier.weight(1f))
                            Pill("$count blocked", GK.Gold, GK.GoldDeep)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showReport.value) WeeklyReportDialog { showReport.value = false }
}

@Composable
private fun StatTile(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(GK.Card, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        AnimatedCounter(value, GK.Gold, 28.sp)
        Text(label, color = GK.Muted, fontSize = 13.sp)
    }
}

@Composable
private fun GuardCard(
    icon: ImageVector,
    title: String,
    detail: String,
    on: Boolean,
    action: String,
    onClick: () -> Unit,
) {
    val dot by animateColorAsState(if (on) GK.Safe else GK.Danger, tween(500), label = "dot")
    val iconBg by animateColorAsState(if (on) GK.SafeDeep else GK.Panel, tween(500), label = "iconBg")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(GK.Card, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background(iconBg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (on) GK.Safe else GK.Muted)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = GK.Text, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(8.dp).background(dot, CircleShape))
            }
            Text(detail, color = GK.Muted, fontSize = 13.sp)
        }
        Button(
            onClick = onClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (on) GK.Panel else GK.Gold,
                contentColor = if (on) GK.Text else GK.Night,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        ) { Text(action, fontSize = 13.sp) }
    }
}
