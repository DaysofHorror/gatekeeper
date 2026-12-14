package uk.co.bedroomcodestudios.gatekeeper.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import uk.co.bedroomcodestudios.gatekeeper.data.Store

@Composable
fun HomeScreen(resumeTick: Int, goTo: (Int) -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val callGuardOn = remember(resumeTick, refresh) { Guards.callGuardOn(context) }
    val firewallOn by Store.vpnRunning.collectAsState()
    val callLog by Store.callLog.collectAsState()
    val trackersToday by Store.trackersToday.collectAsState()
    val trackersAllTime by Store.trackersAllTime.collectAsState()
    val checks by Store.checksRun.collectAsState()

    val callsBlockedToday = callLog.count { it.blocked && Store.isToday(it.time) }
    val trackersBlockedToday = trackersToday.values.sum()

    val callLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) Guards.startFirewall(context)
    }

    val guardsOn = listOf(callGuardOn, firewallOn).count { it }
    val (statusText, statusColor, statusBg) = when (guardsOn) {
        2 -> Triple("Fully protected", GK.Safe, GK.SafeDeep)
        1 -> Triple("Partly protected", GK.Caution, GK.CautionDeep)
        else -> Triple("Not protected yet", GK.Danger, GK.DangerDeep)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        ScreenTitle("Gatekeeper", "Scam & Tracker Shield")

        // Status hero
        Column(
            Modifier
                .fillMaxWidth()
                .background(GK.Panel, RoundedCornerShape(24.dp))
                .border(1.dp, GK.Line, RoundedCornerShape(24.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .background(statusBg, CircleShape)
                    .border(3.dp, statusColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Shield, null, tint = statusColor, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(statusText, color = statusColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("$guardsOn of 2 guards switched on", color = GK.Muted, fontSize = 14.sp)
        }

        SectionLabel("Today")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Calls blocked", callsBlockedToday.toString(), Modifier.weight(1f))
            StatTile("Trackers blocked", trackersBlockedToday.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Trackers all time", trackersAllTime.toString(), Modifier.weight(1f))
            StatTile("Messages checked", checks.toString(), Modifier.weight(1f))
        }

        SectionLabel("Guards")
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
        GuardCard(
            icon = Icons.Outlined.VisibilityOff,
            title = "Tracker firewall",
            detail = if (firewallOn) "Blocking tracking and ad servers in every app"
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
        GuardCard(
            icon = Icons.Outlined.Search,
            title = "Scam checker",
            detail = "Share any text, email or link to Gatekeeper, or paste it here",
            on = true,
            action = "Check",
        ) { goTo(2) }

        if (trackersToday.isNotEmpty()) {
            SectionLabel("Nosiest apps today")
            Panel {
                trackersToday.entries.sortedByDescending { it.value }.take(5).forEach { (app, count) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(app, color = GK.Text, modifier = Modifier.weight(1f))
                        Pill("$count blocked", GK.Gold, GK.GoldDeep)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(GK.Card, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Text(value, color = GK.Gold, fontSize = 28.sp, fontWeight = FontWeight.Bold)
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
                .background(if (on) GK.SafeDeep else GK.Panel, CircleShape),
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
                Box(Modifier.size(8.dp).background(if (on) GK.Safe else GK.Danger, CircleShape))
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

