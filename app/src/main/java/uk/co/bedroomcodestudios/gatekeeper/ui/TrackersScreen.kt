package uk.co.bedroomcodestudios.gatekeeper.ui

import uk.co.bedroomcodestudios.gatekeeper.xray.DataTypes
import uk.co.bedroomcodestudios.gatekeeper.vpn.ThreatLists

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
import uk.co.bedroomcodestudios.gatekeeper.data.AppSummary
import uk.co.bedroomcodestudios.gatekeeper.data.DnsEvent
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.vpn.Blocklist
import uk.co.bedroomcodestudios.gatekeeper.vpn.Category
import uk.co.bedroomcodestudios.gatekeeper.vpn.TrackerInfo
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    val paused by Store.vpnPaused.collectAsState()
    val autoPause by Store.autoPauseInCar.collectAsState()
    val bypass by Store.bypassApps.collectAsState()
    val carBt by Store.carBluetooth.collectAsState()
    var pickBypass by remember { mutableStateOf(false) }
    var pickCar by remember { mutableStateOf(false) }
    val custom by Store.customBlockDomains.collectAsState()
    var blockedOnly by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<DnsEvent?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var view by remember { mutableIntStateOf(0) }
    var company by remember { mutableStateOf<String?>(null) }
    var appSheet by remember { mutableStateOf<AppSummary?>(null) }
    var pickSleep by remember { mutableStateOf(false) }
    val statsVersion by Stats.version.collectAsState()
    val sleeping by Store.sleepingApps.collectAsState()
    val companyTotals = remember(statsVersion, view) { if (view == 1) Stats.companyTotals(7) else emptyList() }
    val appSummaries = remember(statsVersion, view, sleeping) { if (view == 2) Stats.appSummaries(7) else emptyList() }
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
                        Text(
                            when {
                                running -> "Scanning for trackers"
                                paused -> "Paused for the car"
                                else -> "Firewall off"
                            },
                            color = if (paused) GK.Caution else GK.Text, fontWeight = FontWeight.SemiBold,
                        )
                        Text("${today.values.sum()} blocked today", color = GK.Muted, fontSize = 13.sp)
                    }
                }
                ToggleRow(
                    title = if (running || paused) "Firewall is on" else "Firewall is off",
                    detail = "Blocks ${Blocklist.size} known tracking and advertising servers. Works on the phone itself, so nothing is sent to us.",
                    checked = running || paused,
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

        item {
            Panel(Modifier.padding(top = 8.dp)) {
                Text("In the car", color = GK.Text, fontWeight = FontWeight.SemiBold)
                ToggleRow(
                    "Pause in the car",
                    "Steps aside when your phone connects to the car (its Bluetooth or Android Auto), then switches back on when you leave.",
                    autoPause,
                ) { Store.setAutoPauseInCar(it) }
                Row(
                    Modifier.fillMaxWidth().clickable { pickCar = true }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Your car's Bluetooth", color = GK.Text, fontWeight = FontWeight.Medium)
                        Text(
                            carBt?.second?.let { "$it: pauses as soon as the phone connects, so wireless Android Auto can link up." }
                                ?: "Not set. Choose your car so the firewall pauses before Android Auto starts (recommended for wireless Android Auto).",
                            color = if (carBt == null) GK.Caution else GK.Muted, fontSize = 13.sp,
                        )
                    }
                    Text(if (carBt == null) "Choose ›" else "Change ›", color = GK.Gold, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { pickBypass = true }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Never filter these apps", color = GK.Text, fontWeight = FontWeight.Medium)
                        Text(
                            "${bypass.size} app${if (bypass.size == 1) "" else "s"} skip the firewall completely (Android Auto is included). Add any app that stops working.",
                            color = GK.Muted, fontSize = 13.sp,
                        )
                    }
                    Text("Edit ›", color = GK.Gold, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        item { ThreatPanel(running) }

        item { SegmentedTabs(listOf("Live", "Companies", "Apps", "Activity", "X-ray"), view) { view = it } }

        when (view) {
            1 -> item {
                Column {
                    Text("Who's watching you this week", color = GK.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 6.dp))
                    Text("Each bubble is a company that tried to track you. The bigger it is, the more it tried. Tap one to see which apps let it in.", color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
                    CompanyBubbles(companyTotals) { company = it }
                    if (companyTotals.size > 16) {
                        Text("+ ${companyTotals.size - 16} smaller companies", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                    }
                }
            }
            2 -> item { Column { AppScores(appSummaries, sleeping, onTap = { appSheet = it }, onPickSleep = { pickSleep = true }) } }
            3 -> item { Column { ActivityView(statsVersion) } }
            4 -> item { Column { XrayView() } }
            else -> {}
        }
        if (view == 0) {
        if (today.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionLabel("Trackers blocked today, by app") }
                    TextButton(onClick = { confirmReset = true }) { Text("Reset", color = GK.Gold) }
                }
            }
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
                if (log.isNotEmpty()) {
                    TextButton(onClick = { Store.clearDnsLog() }) { Text("Clear", color = GK.Gold) }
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
                if (e.note == "Asleep") Pill("Asleep", GK.Muted, GK.Panel)
                else if (e.note == "Dangerous site") Pill("Dangerous", GK.Danger, GK.DangerDeep)
                else if (e.blocked) Pill("Blocked", GK.Danger, GK.DangerDeep) else Pill("Allowed", GK.Safe, GK.SafeDeep)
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
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = GK.Panel,
            title = { Text("Reset today's counts?", color = GK.Text) },
            text = { Text("Clears the per-app totals for today. Your all-time total is kept.", color = GK.Muted) },
            confirmButton = {
                TextButton(onClick = { Store.resetTrackersToday(); confirmReset = false }) { Text("Reset", color = GK.Gold) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel", color = GK.Muted) } },
        )
    }

    selected?.let { e -> TrackerSheet(e, log) { selected = null } }
    company?.let { c -> CompanySheet(c) { company = null } }
    appSheet?.let { a -> AppSheet(a) { appSheet = null } }
    if (pickSleep) SleepPicker { pickSleep = false }
    if (pickBypass) BypassPicker { pickBypass = false }
    if (pickCar) CarPicker { pickCar = false }
}

@Composable
private fun TrackerSheet(e: DnsEvent, log: List<DnsEvent>, onClose: () -> Unit) {
    val reported = remember(e.domain) { Blocklist.isReportedScam(e.domain) }
    val details = remember(e.domain, reported) { TrackerInfo.lookup(e.domain, reported) }
    val base = remember(e.domain) { TrackerInfo.baseDomain(e.domain) }
    val why = remember(e.domain) {
        when (e.note) {
            "Asleep" -> "Blocked because you put ${e.app} to sleep"
            "Dangerous site" -> ThreatLists.match(e.domain)?.let { "On the ${it.name.lowercase()} list: ${it.detail}" } ?: "Blocked as a dangerous site"
            else -> Blocklist.reason(e.domain)
        }
    }
    val sameBase = log.filter { TrackerInfo.baseDomain(it.domain) == base }
    val askedBy = sameBase.groupingBy { it.app }.eachCount().entries.sortedByDescending { it.value }
    val catColor = when {
        details == null -> GK.Muted
        details.category == Category.SCAM -> GK.Danger
        details.category.tracker -> GK.Caution
        else -> GK.Safe
    }
    val catBg = when {
        details == null -> GK.Card
        details.category == Category.SCAM -> GK.DangerDeep
        details.category.tracker -> GK.CautionDeep
        else -> GK.SafeDeep
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = GK.Panel,
        title = {
            Column {
                Text(details?.company ?: base, color = GK.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(details?.category?.label ?: "Unknown", catColor, catBg)
                    if (e.blocked) Pill("Blocked", GK.Danger, GK.DangerDeep) else Pill("Allowed", GK.Safe, GK.SafeDeep)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("WHAT IT DOES", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    details?.whatItDoes
                        ?: (TrackerInfo.guessFromName(e.domain)?.let { "Not in Gatekeeper's guide yet. $it" }
                            ?: "Not in Gatekeeper's guide yet. It belongs to $base. If you don't recognise it and the app works without it, blocking it is safe."),
                    color = GK.Text, fontSize = 14.sp,
                )

                Spacer(Modifier.height(14.dp))
                Text("FULL ADDRESS", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                Text(e.domain, color = GK.Gold, fontSize = 13.sp)
                if (e.domain != base) {
                    Text("A server belonging to $base", color = GK.Muted, fontSize = 12.sp)
                }

                Spacer(Modifier.height(14.dp))
                Text("WHY ${if (e.blocked) "BLOCKED" else "ALLOWED"}", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                Text(why, color = GK.Text, fontSize = 13.sp)

                if (details != null && details.category.tracker) {
                    SheetLabel("What it typically collects")
                    DataTypeChips(DataTypes.forCompany(details.company, details.category))
                    Text(
                        "These are the kinds of data ${details.company}'s tools usually gather. Because this was ${if (e.blocked) "blocked, none of it was sent." else "allowed, it may have been sent."}",
                        color = GK.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (details?.category?.tracker == true || e.blocked) {
                    TrackerTimeline(details?.company, base)
                } else {
                    Spacer(Modifier.height(14.dp))
                    Text("APPS THAT CONTACTED $base".uppercase(), color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                    askedBy.take(6).forEach { (app, count) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(app, color = GK.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text("$count×", color = GK.Gold, fontSize = 13.sp)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "Gatekeeper sees which server an app contacts, not the content, so it can't show the ad itself.",
                    color = GK.Muted, fontSize = 11.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (e.blocked) Store.allowDomain(e.domain) else Store.blockDomain(base)
                onClose()
            }) { Text(if (e.blocked) "Always allow" else "Block $base", color = GK.Gold) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("Close", color = GK.Muted) }
        },
    )
}
