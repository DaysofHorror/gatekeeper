package uk.co.bedroomcodestudios.gatekeeper.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.bedroomcodestudios.gatekeeper.data.SensorEvent
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.net.Breach
import uk.co.bedroomcodestudios.gatekeeper.net.Community
import uk.co.bedroomcodestudios.gatekeeper.watch.Alerts
import uk.co.bedroomcodestudios.gatekeeper.watch.GuardListenerService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrivacyScreen(resumeTick: Int, showSpy: MutableState<Boolean>) {
    var showTidy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val watchOn = remember(resumeTick, refresh) { Guards.watchOn(context) }
    val usageOn = remember(resumeTick, refresh) { Guards.usageAccessOn(context) }
    val notifyOn = remember(resumeTick, refresh) { Alerts.canPost(context) }
    val watch by Store.watchSettings.collectAsState()
    val sensors by Store.sensorLog.collectAsState()
    val hideShort by Store.sensorHideShort.collectAsState()
    var sensorFilter by remember { mutableIntStateOf(2) } // 0 Camera, 1 Mic, 2 All
    LaunchedEffect(resumeTick) { Store.pruneSensors() }
    val sensorGroups = remember(sensors, hideShort, sensorFilter) {
        groupSensors(
            sensors.filter { e ->
                (sensorFilter == 2 || e.sensor == (if (sensorFilter == 0) "Camera" else "Microphone")) &&
                    !(hideShort && isBlip(e))
            },
        )
    }
    val communityNumbers by Store.communityNumbers.collectAsState()
    val communityDomains by Store.communityDomains.collectAsState()
    val synced by Store.communitySynced.collectAsState()
    val reportsSent by Store.reportsSent.collectAsState()
    var syncState by remember { mutableStateOf<String?>(null) }

    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var breachResult by remember { mutableStateOf<Int?>(null) }
    var checking by remember { mutableStateOf(false) }

    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val dayFormat = remember { SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK) }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        item { ScreenTitle("Privacy", "Spy check, message watch, mic & camera log, password check") }
        item { SpyCheckCard { showSpy.value = true } }
        item { ForgottenAppsCard { showTidy = true } }

        // ---------- Message watch ----------
        item {
            SectionLabel("Message watch")
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(if (watchOn) GK.Safe else GK.Danger, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (watchOn) "On: checking new texts and emails" else "Off",
                        color = GK.Text, fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "Gatekeeper reads new message and email notifications on your phone, checks them for scams and warns you straight away. Nothing leaves your phone.",
                    color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                )
                if (!watchOn) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val intent = Guards.watchSettingsIntent(context)
                            try { settingsLauncher.launch(intent) } catch (e: Exception) { settingsLauncher.launch(Guards.watchListIntent()) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
                    ) { Text("Turn on message watch") }
                    Text(
                        "Greyed out or \"Restricted setting\"? Android does this for apps installed outside the Play Store. Open App info, tap ⋮ (top right) → Allow restricted settings, then try again.",
                        color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                    TextButton(onClick = { settingsLauncher.launch(Guards.appInfoIntent(context)) }) {
                        Text("Open App info", color = GK.Gold)
                    }
                }
                if (!notifyOn && Build.VERSION.SDK_INT >= 33) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text("Allow Gatekeeper to show warnings", color = GK.Text)
                    }
                }
                ToggleRow("Check texts", "Messages, WhatsApp, Telegram, Signal, Messenger", watch.watchTexts) { on ->
                    Store.updateWatchSettings { it.copy(watchTexts = on) }
                }
                ToggleRow("Check emails", "Gmail, Samsung Email, Outlook, Yahoo Mail", watch.watchEmails) { on ->
                    Store.updateWatchSettings { it.copy(watchEmails = on) }
                }
            }
        }

        // ---------- Mic & camera ----------
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionLabel("Microphone & camera log") }
                if (sensors.isNotEmpty()) SensorClearMenu()
            }
            Panel {
                ToggleRow(
                    "Log mic & camera use",
                    "Records when they switch on and off. Needs message watch to be on.",
                    watch.logSensors,
                ) { on ->
                    Store.updateWatchSettings { it.copy(logSensors = on) }
                    GuardListenerService.instance?.refreshSensors()
                }
                ToggleRow(
                    "Hide quick blips (under 2 seconds)",
                    "Apps often switch the mic or camera on for a split second, e.g. to check it works. Uses still going on are always shown.",
                    hideShort,
                ) { Store.setSensorHideShort(it) }
                if (!usageOn) {
                    Text(
                        "Allow usage access so Gatekeeper can show which app was on screen at the time.",
                        color = GK.Muted, fontSize = 12.sp,
                    )
                    TextButton(onClick = { settingsLauncher.launch(Guards.usageAccessIntent()) }) {
                        Text("Allow usage access", color = GK.Gold)
                    }
                }
            }
            if (sensors.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val camCount = sensors.count { it.sensor == "Camera" }
                val micCount = sensors.count { it.sensor == "Microphone" }
                SegmentedTabs(listOf("Camera ($camCount)", "Mic ($micCount)", "All"), sensorFilter) { sensorFilter = it }
            }
        }
        if (sensorGroups.isEmpty()) {
            item {
                Text(
                    when {
                        !watchOn -> "Turn on message watch to start the log."
                        sensors.isEmpty() -> "Nothing logged yet. Open the camera or make a voice note to test it."
                        hideShort -> "Nothing to show. Quick blips under 2 seconds are hidden."
                        else -> "Nothing to show for this filter."
                    },
                    color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
                )
            }
        }
        itemsIndexed(sensorGroups.take(100), key = { _, g -> g.events.first().id }) { i, g ->
            Reveal(if (i < 8) i else 0) { SensorGroupRow(g, dayFormat) }
        }
        if (sensors.isNotEmpty()) {
            item {
                val hidden = if (hideShort) sensors.count { isBlip(it) } else 0
                Text(
                    (if (hidden > 0) "$hidden quick blip${if (hidden == 1) "" else "s"} hidden. " else "") +
                        "Entries older than 7 days are deleted automatically.",
                    color = GK.Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // ---------- Password check ----------
        item {
            SectionLabel("Has my password been leaked?")
            Panel {
                Text(
                    "Checks the password against more than 900 million leaked passwords. Your password never leaves the phone: only the first 5 characters of a scrambled fingerprint of it are sent.",
                    color = GK.Muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; breachResult = null },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "Hide" else "Show", color = GK.Muted, fontSize = 12.sp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = password.isNotEmpty() && !checking,
                    onClick = {
                        checking = true
                        val pw = password
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { Breach.timesPwned(pw) }
                            breachResult = result
                            checking = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
                ) { Text(if (checking) "Checking…" else "Check password") }

                breachResult?.let { count ->
                    Spacer(Modifier.height(12.dp))
                    Reveal {
                        val (msg, color, bg) = when {
                            count < 0 -> Triple("Couldn't check right now. Are you online?", GK.Caution, GK.CautionDeep)
                            count == 0 -> Triple("Good news: this password hasn't appeared in any known leak.", GK.Safe, GK.SafeDeep)
                            else -> Triple(
                                "Leaked ${"%,d".format(count)} times! Stop using this password anywhere and change it on every account that uses it.",
                                GK.Danger, GK.DangerDeep,
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(bg, RoundedCornerShape(14.dp))
                                .padding(14.dp)
                        ) { Text(msg, color = color, fontWeight = FontWeight.Medium) }
                    }
                }
            }
        }

        // ---------- Community ----------
        item {
            SectionLabel("Shared scam reports")
            Panel {
                Text(
                    "Numbers and websites reported by Gatekeeper users are blocked automatically and flagged in the scam checker.",
                    color = GK.Muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MiniStat("Scam numbers", communityNumbers.size, Modifier.weight(1f))
                    MiniStat("Scam websites", communityDomains.size, Modifier.weight(1f))
                    MiniStat("You reported", reportsSent, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (synced == 0L) "Not synced yet" else "Last updated ${dayFormat.format(Date(synced))}",
                    color = GK.Muted, fontSize = 12.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        syncState = "Updating…"
                        Community.sync(force = true) { ok -> syncState = if (ok) "Up to date" else "Couldn't reach the server" }
                    }) { Text("Update now", color = GK.Gold) }
                    syncState?.let { Text(it, color = GK.Muted, fontSize = 12.sp) }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    if (showSpy.value) SpyCheckScreen { showSpy.value = false }
    if (showTidy) ForgottenAppsScreen(resumeTick) { showTidy = false }
}

@Composable
private fun MiniStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(GK.Panel, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        AnimatedCounter(value, GK.Gold, 20.sp)
        Text(label, color = GK.Muted, fontSize = 11.sp)
    }
}

/** A use under 2 seconds that has finished. */
private fun isBlip(e: SensorEvent): Boolean = e.end != null && e.end - e.start < 2000

/** Back-to-back uses by the same app, of the same sensor, on the same day, shown as one row. */
private class SensorGroup(val events: List<SensorEvent>) {
    val first get() = events.first()
    val live get() = events.any { it.end == null }
    val newest get() = events.maxOf { it.start }
    val oldest get() = events.minOf { it.start }
    val totalMs get() = events.sumOf { ((it.end ?: System.currentTimeMillis()) - it.start).coerceAtLeast(0L) }
    val anyScreenOff get() = events.any { !it.screenOn }
}

private fun groupSensors(list: List<SensorEvent>): List<SensorGroup> {
    val day = java.util.Calendar.getInstance()
    fun dayOf(t: Long): Int { day.timeInMillis = t; return day.get(java.util.Calendar.YEAR) * 1000 + day.get(java.util.Calendar.DAY_OF_YEAR) }
    val out = mutableListOf<MutableList<SensorEvent>>()
    list.sortedByDescending { it.start }.forEach { e ->
        val last = out.lastOrNull()?.last()
        if (last != null && e.end != null && last.end != null &&
            last.sensor == e.sensor && last.foregroundApp == e.foregroundApp && last.screenOn == e.screenOn &&
            dayOf(last.start) == dayOf(e.start)
        ) out.last() += e else out += mutableListOf(e)
    }
    return out.map { SensorGroup(it) }
}

private fun durationText(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${s % 60}s"
        else -> "${s / 3600}h ${(s % 3600) / 60}m"
    }
}

@Composable
private fun SensorClearMenu() {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("Clear ▾", color = GK.Gold) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = GK.Panel) {
            DropdownMenuItem(
                text = { Text("Clear camera only", color = GK.Text) },
                leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, tint = GK.Gold) },
                onClick = { Store.clearSensors("Camera"); open = false },
            )
            DropdownMenuItem(
                text = { Text("Clear mic only", color = GK.Text) },
                leadingIcon = { Icon(Icons.Outlined.Mic, null, tint = GK.Gold) },
                onClick = { Store.clearSensors("Microphone"); open = false },
            )
            DropdownMenuItem(
                text = { Text("Clear all", color = GK.Danger) },
                onClick = { Store.clearSensors(); open = false },
            )
        }
    }
}

@Composable
private fun SensorGroupRow(g: SensorGroup, format: SimpleDateFormat) {
    val e = g.first
    val isMic = e.sensor == "Microphone"
    val live = g.live
    val count = g.events.size
    var expanded by remember { mutableStateOf(false) }
    val timeOnly = remember { SimpleDateFormat("HH:mm", Locale.UK) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(GK.Card, RoundedCornerShape(14.dp))
            .clickable(enabled = count > 1) { expanded = !expanded }
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(if (live) GK.DangerDeep else GK.Panel, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (isMic) Icons.Outlined.Mic else Icons.Outlined.PhotoCamera,
                    contentDescription = e.sensor,
                    tint = if (live) GK.Danger else GK.Gold,
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            ) {
                val who = if (e.screenOn) e.foregroundApp else "Screen off"
                Text(
                    "${if (isMic) "Mic" else "Camera"} · $who",
                    color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val whenText = if (count > 1 && timeOnly.format(Date(g.oldest)) != timeOnly.format(Date(g.newest)))
                    "${format.format(Date(g.oldest))} – ${timeOnly.format(Date(g.newest))}"
                else format.format(Date(g.newest))
                Text(
                    (if (live) "In use now" else if (count > 1) "${durationText(g.totalMs)} in total" else durationText(g.totalMs)) + " · $whenText",
                    color = GK.Muted, fontSize = 12.sp, maxLines = 2,
                )
            }
            if (count > 1) Pill("×$count", GK.Gold, GK.GoldDeep)
            if (g.anyScreenOff) {
                Spacer(Modifier.width(6.dp))
                Pill("Screen off", GK.Danger, GK.DangerDeep)
            }
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            g.events.forEach { x ->
                Row(Modifier.fillMaxWidth().padding(start = 50.dp, top = 3.dp)) {
                    Text(timeOnly.format(Date(x.start)), color = GK.Muted, fontSize = 12.sp, modifier = Modifier.width(56.dp))
                    Text(durationText(((x.end ?: System.currentTimeMillis()) - x.start).coerceAtLeast(0L)), color = GK.Text, fontSize = 12.sp)
                }
            }
        } else if (count > 1) {
            Text("Tap to see each one", color = GK.Muted.copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.padding(start = 50.dp, top = 4.dp))
        }
    }
}
