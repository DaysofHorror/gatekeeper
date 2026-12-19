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
                if (sensors.isNotEmpty()) {
                    TextButton(onClick = { Store.clearSensors() }) { Text("Clear", color = GK.Gold) }
                }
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
        }
        if (sensors.isEmpty()) {
            item {
                Text(
                    if (watchOn) "Nothing logged yet. Open the camera or make a voice note to test it."
                    else "Turn on message watch to start the log.",
                    color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
                )
            }
        }
        itemsIndexed(sensors.take(100)) { i, e ->
            Reveal(if (i < 8) i else 0) { SensorRow(e, dayFormat) }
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

@Composable
private fun SensorRow(e: SensorEvent, format: SimpleDateFormat) {
    val isMic = e.sensor == "Microphone"
    val live = e.end == null
    val duration = ((e.end ?: System.currentTimeMillis()) - e.start).coerceAtLeast(0L) / 1000
    val durationText = when {
        live -> "in use now"
        duration < 60 -> "${duration}s"
        else -> "${duration / 60}m ${duration % 60}s"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(GK.Card, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
            Text("${e.sensor} · $durationText", color = GK.Text, fontWeight = FontWeight.Medium)
            Text(
                "${format.format(Date(e.start))} · " + if (e.screenOn) "while ${e.foregroundApp} was open" else "screen was off",
                color = GK.Muted, fontSize = 12.sp, maxLines = 2,
            )
        }
        if (!e.screenOn) Pill("Screen off", GK.Danger, GK.DangerDeep)
    }
}
