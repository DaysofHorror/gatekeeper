package uk.co.bedroomcodestudios.gatekeeper.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.co.bedroomcodestudios.gatekeeper.data.DnsEvent
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.vpn.Blocklist
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrackersScreen() {
    val context = LocalContext.current
    val running by Store.vpnRunning.collectAsState()
    val log by Store.dnsLog.collectAsState()
    val today by Store.trackersToday.collectAsState()
    val allowed by Store.allowDomains.collectAsState()
    val custom by Store.customBlockDomains.collectAsState()
    var blockedOnly by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<DnsEvent?>(null) }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.UK) }

    LaunchedEffect(Unit) { Blocklist.load(context) }

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) Guards.startFirewall(context)
    }

    val shown = if (blockedOnly) log.filter { it.blocked } else log

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        item { ScreenTitle("Tracker firewall", "See and stop apps reporting on you") }

        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadarSweep(active = running, color = if (running) GK.Gold else GK.Muted, size = 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (running) "Scanning for trackers" else "Firewall paused", color = GK.Text, fontWeight = FontWeight.SemiBold)
                        Text("${today.values.sum()} blocked today", color = GK.Muted, fontSize = 13.sp)
                    }
                }
                ToggleRow(
                    title = if (running) "Firewall is on" else "Firewall is off",
                    detail = "Blocks ${Blocklist.size} known tracking and advertising servers. Works on the phone itself, so nothing is sent to us.",
                    checked = running,
                ) { on ->
                    if (on) {
                        val ask = Guards.firewallPermissionIntent(context)
                        if (ask != null) vpnLauncher.launch(ask) else Guards.startFirewall(context)
                    } else {
                        Guards.stopFirewall(context)
                    }
                }
                Text(
                    "Tip: if Private DNS is set to a specific provider in your phone's settings, apps skip the firewall. Set it to Automatic or Off.",
                    color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        if (today.isNotEmpty()) {
            item { SectionLabel("Trackers blocked today, by app") }
            item {
                Panel {
                    val max = (today.values.maxOrNull() ?: 1).coerceAtLeast(1)
                    today.entries.sortedByDescending { it.value }.take(10).forEach { (app, count) ->
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Row {
                                Text(app, color = GK.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$count", color = GK.Gold, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.fillMaxWidth().height(6.dp).background(GK.Panel, RoundedCornerShape(3.dp))) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(count.toFloat() / max)
                                        .height(6.dp)
                                        .background(GK.Gold, RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionLabel("Live activity") }
                TextButton(onClick = { blockedOnly = !blockedOnly }) {
                    Text(if (blockedOnly) "Show all" else "Blocked only", color = GK.Gold)
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (running) "Waiting for apps to make requests… open a few apps and come back."
                    else "Turn the firewall on to see which apps contact trackers.",
                    color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
                )
            }
        }
        itemsIndexed(shown.take(200)) { i, e ->
            Reveal(if (i < 8) i else 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .background(GK.Card, RoundedCornerShape(12.dp))
                    .clickable { selected = e }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.domain, color = GK.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${e.app} · ${timeFormat.format(Date(e.time))}", color = GK.Muted, fontSize = 12.sp, maxLines = 1)
                }
                Spacer(Modifier.width(8.dp))
                if (e.blocked) Pill("Blocked", GK.Danger, GK.DangerDeep) else Pill("Allowed", GK.Safe, GK.SafeDeep)
            }
            }
        }

        if (allowed.isNotEmpty() || custom.isNotEmpty()) {
            item { SectionLabel("Your changes") }
            items((custom.map { it to true } + allowed.map { it to false }).sortedBy { it.first }) { (domain, isBlock) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .background(GK.Card, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(domain, color = GK.Text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (isBlock) Pill("Always block", GK.Danger, GK.DangerDeep) else Pill("Always allow", GK.Safe, GK.SafeDeep)
                    TextButton(onClick = { Store.resetDomain(domain) }) { Text("Undo", color = GK.Gold, fontSize = 12.sp) }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    selected?.let { e ->
        AlertDialog(
            onDismissRequest = { selected = null },
            containerColor = GK.Panel,
            title = { Text(e.domain, color = GK.Text, fontSize = 18.sp) },
            text = {
                Text(
                    if (e.blocked) "${e.app} tried to contact this server and Gatekeeper blocked it. If ${e.app} stops working properly, allow it."
                    else "${e.app} contacted this server. If you think it's a tracker, block it.",
                    color = GK.Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (e.blocked) Store.allowDomain(e.domain) else Store.blockDomain(e.domain)
                    selected = null
                }) { Text(if (e.blocked) "Always allow" else "Always block", color = GK.Gold) }
            },
            dismissButton = {
                TextButton(onClick = { selected = null }) { Text("Cancel", color = GK.Muted) }
            },
        )
    }
}
