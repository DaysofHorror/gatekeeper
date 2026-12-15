package uk.co.bedroomcodestudios.gatekeeper.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uk.co.bedroomcodestudios.gatekeeper.spy.Access
import uk.co.bedroomcodestudios.gatekeeper.spy.AppAccess
import uk.co.bedroomcodestudios.gatekeeper.spy.Finding
import uk.co.bedroomcodestudios.gatekeeper.spy.Level
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyCheck
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyReport
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyStore
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyWatch
import uk.co.bedroomcodestudios.gatekeeper.spy.TagFinder
import uk.co.bedroomcodestudios.gatekeeper.spy.TagSighting
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ukDateTime = SimpleDateFormat("d/M/yy HH:mm", Locale.UK)

private fun levelColours(l: Level): Pair<Color, Color> = when (l) {
    Level.DANGER -> GK.Danger to GK.DangerDeep
    Level.WARN -> GK.Caution to GK.CautionDeep
    Level.INFO -> GK.Gold to GK.GoldDeep
    Level.OK -> GK.Safe to GK.SafeDeep
}

/** The card on the Privacy tab that opens the Spy check. */
@Composable
fun SpyCheckCard(onOpen: () -> Unit) {
    val last by SpyStore.lastCheck.collectAsState()
    val changes by SpyStore.changes.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(Brush.horizontalGradient(listOf(GK.GoldDeep, GK.Panel)), RoundedCornerShape(20.dp))
            .border(1.dp, GK.Gold.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            .clickable { onOpen() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadarSweep(active = true, color = GK.Gold, size = 48.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Spy check", color = GK.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "Spy apps, who can read your screen, snooping certificates and tracker tags." +
                    if (last > 0) "\nLast checked ${ukDateTime.format(Date(last))}" else "",
                color = GK.Muted, fontSize = 12.sp,
            )
        }
        if (changes.isNotEmpty()) Pill("${changes.size} new", GK.Caution, GK.CautionDeep)
        Icon(Icons.Outlined.ChevronRight, null, tint = GK.Gold)
    }
}

@Composable
fun SpyCheckScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<SpyReport?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("") }
    var view by remember { mutableIntStateOf(0) }
    val trusted by SpyStore.trusted.collectAsState()

    fun run() {
        if (scanning) return
        scanning = true
        scope.launch {
            val stages = listOf("Checking installed apps…", "Comparing with 648 known spy apps…", "Checking who can read your screen…", "Looking for snooping certificates…", "Checking phone security…")
            val ticker = launch { var i = 0; while (isActive) { stage = stages[i % stages.size]; i++; delay(700) } }
            val r = SpyCheck.run(context)
            delay(1200) // let the animation finish a sweep
            ticker.cancel()
            SpyStore.addChanges(SpyCheck.diffAndSnapshot(r.apps))
            SpyStore.markChecked()
            report = r
            scanning = false
        }
    }
    LaunchedEffect(Unit) { run() }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = GK.Night) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = GK.Text) }
                    Text("Spy check", color = GK.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { run() }, enabled = !scanning) { Text("Re-check", color = GK.Gold) }
                }
                Verdict(report, scanning, stage, trusted)
                SegmentedTabs(listOf("Check-up", "Access", "Changes", "Tags"), view) { view = it }
                val r = report
                when (view) {
                    0 -> if (r != null && !scanning) CheckupSection(r, trusted)
                    1 -> if (r != null && !scanning) AccessSection(r, trusted)
                    2 -> ChangesSection()
                    else -> TagsSection()
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Verdict

@Composable
private fun Verdict(r: SpyReport?, scanning: Boolean, stage: String, trusted: Set<String>) {
    val level = r?.overall(trusted)
    val (fg, _) = if (scanning || level == null) GK.Gold to GK.GoldDeep else levelColours(level)
    val colour by animateColorAsState(fg, tween(600), label = "verdict")
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "a")
    val pulse by t.animateFloat(0.9f, 1.05f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")

    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r0 = size.minDimension / 2f
                val c = Offset(size.width / 2, size.height / 2)
                for (i in 1..3) drawCircle(colour.copy(alpha = 0.15f), r0 * i / 3f, c, style = Stroke(2f))
                if (scanning) {
                    rotate(angle, c) {
                        drawArc(
                            Brush.sweepGradient(0f to Color.Transparent, 0.8f to Color.Transparent, 1f to colour.copy(alpha = 0.6f), center = c),
                            -90f, 90f, true,
                        )
                    }
                } else {
                    drawCircle(colour.copy(alpha = 0.12f), r0 * 0.78f * pulse, c)
                    drawArc(colour, -90f, 360f, false, style = Stroke(10f, cap = StrokeCap.Round), topLeft = Offset(c.x - r0 * 0.78f, c.y - r0 * 0.78f), size = androidx.compose.ui.geometry.Size(r0 * 1.56f, r0 * 1.56f))
                }
            }
            val icon: ImageVector = when {
                scanning -> Icons.Outlined.Search
                level == Level.DANGER -> Icons.Outlined.GppBad
                level == Level.WARN -> Icons.Outlined.GppMaybe
                else -> Icons.Outlined.VerifiedUser
            }
            Icon(icon, null, tint = colour, modifier = Modifier.size(56.dp))
        }
        Text(
            when {
                scanning -> "Checking your phone…"
                level == Level.DANGER -> "Something needs your attention"
                level == Level.WARN -> "A few things to look at"
                r != null -> "No signs of spying"
                else -> ""
            },
            color = GK.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
        Text(
            if (scanning) stage else "Checked ${r?.apps?.size ?: 0} apps against ${SpyCheck.listSize} known spy apps. Nothing leaves your phone.",
            color = GK.Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- Check-up

@Composable
private fun CheckupSection(r: SpyReport, trusted: Set<String>) {
    val context = LocalContext.current
    val bg by SpyStore.backgroundWatch.collectAsState()

    SectionLabel("Spy apps")
    if (r.stalkerware.isEmpty()) {
        FindingRow(Finding(Level.OK, "No known spy apps", "None of your apps match the ${SpyCheck.listSize} known stalkerware and monitoring apps (list by Echap, a charity that helps people being spied on)."))
    }
    r.stalkerware.forEach { h ->
        val isTrusted = h.app.pkg in trusted
        val level = if (isTrusted) Level.OK else if (h.type == "stalkerware") Level.DANGER else Level.WARN
        AppAlert(
            level = level,
            title = if (h.type == "stalkerware") "${h.app.label} is a known spy app" else "${h.app.label} is a monitoring app",
            detail = (if (h.type == "stalkerware") "Matches ${h.name}" else "Matches ${h.name}, a family-tracking or monitoring app. Fine if you installed it yourself and know who can see the data") +
                (if (h.byCertificate) " (identified by its signature, so it's been renamed to hide)." else ".") +
                if (h.type == "stalkerware") " Someone may be able to see your messages, location and calls. If you're worried about your safety, talk to someone you trust before removing it, as the person who installed it may notice." else "",
            app = h.app, trusted = isTrusted,
        )
    }

    SectionLabel("Hidden apps")
    if (r.hidden.isEmpty()) FindingRow(Finding(Level.OK, "No hidden apps with spy powers", "Every app with access to the mic, camera, location, texts or your screen has an icon you can see."))
    r.hidden.forEach { a ->
        val isTrusted = a.pkg in trusted
        AppAlert(
            level = if (isTrusted) Level.OK else if (Access.ACCESSIBILITY in a.access || Access.DEVICE_ADMIN in a.access) Level.DANGER else Level.WARN,
            title = "${a.label} has no app icon",
            detail = "It's hidden from your app drawer but can use: ${a.access.filter { it.serious || it.special }.joinToString { it.label.lowercase() }}. Spy apps hide like this. Some helper apps do too.",
            app = a, trusted = isTrusted,
        )
    }

    SectionLabel("Snooping certificates")
    if (r.certs.isEmpty()) FindingRow(Finding(Level.OK, "None installed", "Nobody has added a certificate that could let them read your encrypted traffic."))
    r.certs.forEach { c ->
        FindingRow(
            Finding(
                Level.DANGER, "Certificate: ${c.subject}",
                "Issued by ${c.issuer}, valid until ${SimpleDateFormat("d/M/yy", Locale.UK).format(Date(c.expires))}. This lets whoever made it read secure web traffic from this phone. If you didn't add it for work or school, remove it.",
                "Remove in Settings", null,
            ),
        ) { SpyCheck.open(context, *SpyCheck.certSettingsIntents().toTypedArray()) }
    }

    SectionLabel("Phone security")
    r.health.forEach { f -> FindingRow(f) { f.fix?.let { SpyCheck.open(context, it) } } }

    val side = r.sideloaded()
    if (side.isNotEmpty()) {
        var showSide by remember { mutableStateOf(false) }
        TextButton(onClick = { showSide = !showSide }) {
            Text(if (showSide) "Hide apps from outside an app store" else "Show ${side.size} apps from outside an app store", color = GK.Gold)
        }
        if (showSide) side.sortedBy { it.label.lowercase() }.forEach { a -> MiniAppRow(a, a.pkg in trusted, "Installed by ${a.installer ?: "a file or computer"}") }
    }

    SectionLabel("Keep watch")
    Panel {
        ToggleRow(
            "Check in the background",
            "Every 6 hours: alerts you to new spy apps, certificates, hidden apps, or any app that gains access to your mic, camera, location, texts or screen.",
            bg,
        ) { SpyStore.setBackgroundWatch(it); SpyWatch.scheduleApps(context) }
    }
}

@Composable
private fun FindingRow(f: Finding, onFix: (() -> Unit)? = null) {
    val (fg, bg) = levelColours(f.level)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).background(GK.Card, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(30.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
            Icon(
                when (f.level) { Level.OK -> Icons.Outlined.Check; Level.INFO -> Icons.Outlined.Info; Level.WARN -> Icons.Outlined.WarningAmber; Level.DANGER -> Icons.Outlined.Error },
                null, tint = fg, modifier = Modifier.size(18.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(f.title, color = GK.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(f.detail, color = GK.Muted, fontSize = 12.sp)
            if (f.fixLabel != null && onFix != null) {
                TextButton(onClick = onFix, contentPadding = PaddingValues(0.dp)) { Text(f.fixLabel, color = GK.Gold, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun AppAlert(level: Level, title: String, detail: String, app: AppAccess, trusted: Boolean) {
    val context = LocalContext.current
    val (fg, bg) = levelColours(level)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).background(bg, RoundedCornerShape(14.dp)).border(1.dp, fg.copy(alpha = 0.5f), RoundedCornerShape(14.dp)).padding(12.dp),
    ) {
        Text(title, color = fg, fontWeight = FontWeight.Bold)
        Text(detail, color = GK.Text, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        Text(app.pkg, color = GK.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { SpyCheck.open(context, SpyCheck.appDetails(app.pkg)) }) { Text("App info", color = GK.Gold) }
            TextButton(onClick = { SpyCheck.open(context, SpyCheck.uninstall(app.pkg), SpyCheck.appDetails(app.pkg)) }) { Text("Uninstall", color = GK.Danger) }
            TextButton(onClick = { SpyStore.setTrusted(app.pkg, !trusted) }) { Text(if (trusted) "Untrust" else "It's mine", color = GK.Muted) }
        }
    }
}

@Composable
private fun MiniAppRow(a: AppAccess, trusted: Boolean, sub: String) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).background(GK.Card, RoundedCornerShape(12.dp))
            .clickable { SpyCheck.open(context, SpyCheck.appDetails(a.pkg)) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(a.label, color = GK.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = GK.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            trusted -> Pill("Trusted", GK.Safe, GK.SafeDeep)
            a.system -> Pill("Phone", GK.Muted, GK.Panel)
            !a.hasIcon -> Pill("Hidden", GK.Caution, GK.CautionDeep)
        }
    }
}

// ---------------------------------------------------------------- Access

@Composable
private fun AccessSection(r: SpyReport, trusted: Set<String>) {
    val context = LocalContext.current
    var showPhoneApps by remember { mutableStateOf(false) }
    Text(
        "Every app that can watch what you do, grouped by what it's allowed to do. Phone apps from Samsung and Google are hidden unless you show them. Tap an app's Manage button to change it.",
        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp),
    )
    ToggleRow("Show built-in phone apps", "Samsung and Android's own apps, usually fine.", showPhoneApps) { showPhoneApps = it }
    val order = listOf(
        Access.ACCESSIBILITY, Access.DEVICE_ADMIN, Access.NOTIFICATIONS, Access.KEYBOARD, Access.USAGE,
        Access.LOCATION_ALWAYS, Access.MIC, Access.CAMERA, Access.SMS, Access.CALL_LOG, Access.OVERLAY, Access.INSTALL,
    )
    order.forEach { acc ->
        val apps = r.apps.filter { acc in it.access && (showPhoneApps || !it.system) }.sortedBy { it.label.lowercase() }
        if (apps.isEmpty()) return@forEach
        val (fg, _) = if (acc.serious) GK.Caution to GK.CautionDeep else GK.Gold to GK.GoldDeep
        SectionLabel("${acc.label} (${apps.size})")
        Text(acc.detail, color = fg, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
        apps.forEach { a ->
            val isTrusted = a.pkg in trusted
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp).background(GK.Card, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(a.label, color = GK.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            if (a.system) "Built into phone" else null,
                            if (!a.hasIcon) "No icon" else null,
                            if (!a.system && !a.fromStore) "Not from an app store" else null,
                            if (isTrusted) "Trusted" else null,
                        ).joinToString(" · ").ifBlank { a.pkg },
                        color = if (!a.hasIcon && !a.system) GK.Caution else GK.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!a.system) {
                    TextButton(onClick = { SpyStore.setTrusted(a.pkg, !isTrusted) }) {
                        Text(if (isTrusted) "Untrust" else "Trust", color = GK.Muted, fontSize = 12.sp)
                    }
                }
                TextButton(onClick = { SpyCheck.open(context, SpyCheck.settingsFor(acc, a.pkg), SpyCheck.appDetails(a.pkg)) }) {
                    Text("Manage", color = GK.Gold, fontSize = 12.sp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Changes

@Composable
private fun ChangesSection() {
    val context = LocalContext.current
    val changes by SpyStore.changes.collectAsState()
    Text(
        "New apps, and apps that gained access to something sensitive since Gatekeeper last checked. The first check just learns what's normal.",
        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp),
    )
    if (changes.isEmpty()) {
        Panel { Text("Nothing has changed.", color = GK.Safe) }
        return
    }
    changes.forEachIndexed { i, c ->
        Reveal(if (i < 8) i else 0) {
            val serious = c.gained.any { g -> Access.entries.firstOrNull { it.label == g }?.serious == true }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp).background(GK.Card, RoundedCornerShape(12.dp))
                    .clickable { SpyCheck.open(context, SpyCheck.appDetails(c.pkg)) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(if (serious) GK.Caution else GK.Gold, CircleShape))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text((if (c.newApp) "New: " else "") + c.label, color = GK.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text((if (c.newApp) "Can use " else "Now allowed: ") + c.gained.joinToString().lowercase(), color = GK.Muted, fontSize = 12.sp)
                }
                Text(ukDateTime.format(Date(c.time)), color = GK.Muted, fontSize = 11.sp)
            }
        }
    }
    TextButton(onClick = { SpyStore.clearChanges() }) { Text("Clear list", color = GK.Muted) }
}

// ---------------------------------------------------------------- Tags

@Composable
private fun TagsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { TagFinder.init() }
    val all by TagFinder.sightings.collectAsState()
    val ignored by TagFinder.ignored.collectAsState()
    val bgWatch by TagFinder.backgroundWatch.collectAsState()
    var live by remember { mutableStateOf<List<TagSighting>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var hasPerms by remember { mutableStateOf(TagFinder.hasPermissions(context)) }
    val followers = remember(all, ignored) { TagFinder.followers() }

    fun scan() {
        if (scanning) return
        scanning = true
        scope.launch {
            live = emptyList()
            live = TagFinder.scan(context, 20_000, filtered = false) { live = it }
            scanning = false
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPerms = TagFinder.hasPermissions(context)
        if (hasPerms) scan()
    }

    Text(
        "Finds AirTags, Tiles, SmartTags and Google network tags near you. If the same one keeps turning up with you in different places, someone may have hidden it on you or your car.",
        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp),
    )

    if (followers.isNotEmpty()) {
        followers.forEach { f ->
            Column(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).background(GK.DangerDeep, RoundedCornerShape(14.dp))
                    .border(1.dp, GK.Danger, RoundedCornerShape(14.dp)).padding(12.dp),
            ) {
                Text("${f.kind.label} may be travelling with you", color = GK.Danger, fontWeight = FontWeight.Bold)
                Text(
                    "Heard on ${f.times} checks between ${SimpleDateFormat("HH:mm", Locale.UK).format(Date(f.first))} and ${SimpleDateFormat("HH:mm", Locale.UK).format(Date(f.last))}" +
                        (f.metres?.let { ", across about $it m" } ?: "") + ". ${f.kind.tip}",
                    color = GK.Text, fontSize = 12.sp,
                )
                Row {
                    TextButton(onClick = { scan() }) { Text("Scan now to find it", color = GK.Gold) }
                    TextButton(onClick = { TagFinder.setIgnored(f.id, true) }) { Text("It's mine", color = GK.Muted) }
                }
            }
        }
    }

    Panel {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TagRadar(live, scanning) }
        Button(
            onClick = {
                if (!hasPerms) permLauncher.launch(TagFinder.neededPermissions())
                else if (!TagFinder.bluetoothOn(context)) SpyCheck.open(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                else scan()
            },
            enabled = !scanning,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
        ) {
            Text(
                when {
                    scanning -> "Listening… (20 s)"
                    !hasPerms -> "Allow Bluetooth scanning"
                    !TagFinder.bluetoothOn(context) -> "Turn Bluetooth on"
                    else -> "Scan for tags"
                },
            )
        }
        Text("Walk slowly while it listens: the closer you get, the bigger and nearer the dot.", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }

    if (live.isNotEmpty() || scanning) {
        SectionLabel("Heard just now (${live.size})")
        if (live.isEmpty()) Text("Nothing yet…", color = GK.Muted, fontSize = 13.sp)
        live.forEach { s -> TagRow(s, s.id in ignored, previousSightings = all.count { it.id == s.id }) }
    }

    SectionLabel("Watch while I'm out")
    Panel {
        val bgLocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
        ToggleRow(
            "Check for tags every 15 minutes",
            "Only when you're away from your home Wi-Fi. Needs location set to \"Allow all the time\" so Android lets it scan in the background.",
            bgWatch,
        ) { on ->
            TagFinder.setBackgroundWatch(on)
            SpyWatch.scheduleTags(context)
            if (on && !TagFinder.hasBackgroundLocation(context)) {
                bgLocLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }
        }
        if (bgWatch && !TagFinder.hasBackgroundLocation(context)) {
            Text("In the page that opened: Permissions → Location → Allow all the time.", color = GK.Caution, fontSize = 12.sp)
        }
        Text(
            "${all.map { it.id }.distinct().size} tags heard in the last 2 days. ${ignored.size} marked as yours.",
            color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
        )
        Row {
            if (ignored.isNotEmpty()) TextButton(onClick = { ignored.forEach { TagFinder.setIgnored(it, false) } }) { Text("Forget my tags", color = GK.Muted) }
            TextButton(onClick = { TagFinder.clear() }) { Text("Clear history", color = GK.Muted) }
        }
    }
}

@Composable
private fun TagRow(s: TagSighting, mine: Boolean, previousSightings: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).background(GK.Card, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(tagColour(s), CircleShape))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(s.kind.label, color = GK.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                "${TagFinder.distanceLabel(s.rssi)} · ${s.rssi} dBm" +
                    (if (!s.separated) " · owner is nearby" else "") +
                    (if (previousSightings > 1) " · heard $previousSightings times" else ""),
                color = GK.Muted, fontSize = 11.sp,
            )
        }
        TextButton(onClick = { TagFinder.setIgnored(s.id, !mine) }) { Text(if (mine) "Not mine" else "Mine", color = GK.Muted, fontSize = 12.sp) }
    }
}

private fun tagColour(s: TagSighting): Color = when {
    !s.separated -> GK.Muted
    s.rssi >= -60 -> GK.Danger
    s.rssi >= -75 -> GK.Caution
    else -> GK.Gold
}

/** Radar: each tag is a dot, closer to the middle when its signal is stronger. */
@Composable
private fun TagRadar(tags: List<TagSighting>, active: Boolean) {
    val t = rememberInfiniteTransition(label = "tagradar")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "a")
    val blink by t.animateFloat(0.4f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "b")
    Canvas(Modifier.size(220.dp)) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(GK.Gold.copy(alpha = 0.05f), r, c)
        for (i in 1..4) drawCircle(GK.Gold.copy(alpha = 0.2f), r * i / 4f, c, style = Stroke(1.5f))
        if (active) rotate(angle, c) {
            drawArc(Brush.sweepGradient(0f to Color.Transparent, 0.8f to Color.Transparent, 1f to GK.Gold.copy(alpha = 0.55f), center = c), -90f, 90f, true)
        }
        drawCircle(GK.Gold, 6f, c)
        tags.forEach { s ->
            val dist = ((-s.rssi - 40f) / 60f).coerceIn(0.08f, 1f) * r * 0.95f
            val a = Math.toRadians(((s.id.hashCode() and 0xFFFF) % 360).toDouble())
            val p = Offset(c.x + dist * kotlin.math.cos(a).toFloat(), c.y + dist * kotlin.math.sin(a).toFloat())
            val col = tagColour(s)
            drawCircle(col.copy(alpha = 0.25f * blink), 22f, p)
            drawCircle(col, 9f, p)
        }
    }
}
