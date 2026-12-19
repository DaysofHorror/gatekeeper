package uk.co.bedroomcodestudios.gatekeeper.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uk.co.bedroomcodestudios.gatekeeper.data.AppSummary
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.vpn.TrackerInfo
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

val BubblePalette = listOf(
    Color(0xFFF2B544), Color(0xFFFF5C5C), Color(0xFF60A5FA), Color(0xFFA78BFA),
    Color(0xFF3DDC97), Color(0xFFF472B6), Color(0xFF2DD4BF), Color(0xFFFFB020),
)

// ---------------------------------------------------------------- Segmented tabs

@Composable
fun SegmentedTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .background(GK.Card, RoundedCornerShape(14.dp))
            .padding(4.dp)
    ) {
        options.forEachIndexed { i, label ->
            val bg by animateColorAsState(if (i == selected) GK.Gold else Color.Transparent, tween(250), label = "seg$i")
            val fg by animateColorAsState(if (i == selected) GK.Night else GK.Muted, tween(250), label = "segText$i")
            Box(
                Modifier
                    .weight(1f)
                    .background(bg, RoundedCornerShape(10.dp))
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = fg, fontSize = if (options.size >= 5) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------- Bubble map

private data class Bubble(val name: String, val count: Int, val x: Float, val y: Float, val r: Float, val colour: Color)

private fun packBubbles(items: List<Pair<String, Int>>, w: Float, h: Float): List<Bubble> {
    if (items.isEmpty() || w <= 0f) return emptyList()
    val maxCount = items.maxOf { it.second }.coerceAtLeast(1)
    val maxR = min(w, h) * 0.24f
    val minR = 28f
    val placed = mutableListOf<Bubble>()
    val cx = w / 2f
    val cy = h / 2f
    items.forEachIndexed { index, (name, count) ->
        val r = minR + (maxR - minR) * sqrt(count.toFloat() / maxCount)
        var spot: Pair<Float, Float>? = null
        var dist = 0f
        val startAngle = index * 137.5f
        while (spot == null && dist < max(w, h)) {
            var a = 0f
            while (a < 360f) {
                val rad = Math.toRadians((startAngle + a).toDouble())
                val x = cx + dist * cos(rad).toFloat()
                val y = cy + dist * sin(rad).toFloat()
                val inside = x - r >= 0 && x + r <= w && y - r >= 0 && y + r <= h
                val clear = placed.all { p ->
                    val dx = p.x - x
                    val dy = p.y - y
                    sqrt(dx * dx + dy * dy) >= p.r + r + 5f
                }
                if (inside && clear) {
                    spot = x to y
                    break
                }
                a += if (dist == 0f) 360f else 12f
            }
            dist += 5f
        }
        spot?.let { (x, y) -> placed += Bubble(name, count, x, y, r, BubblePalette[index % BubblePalette.size]) }
    }
    return placed
}

@Composable
fun CompanyBubbles(totals: List<Pair<String, Int>>, onTap: (String) -> Unit) {
    if (totals.isEmpty()) {
        EmptyNote("No trackers recorded yet this week. Leave the firewall on and use your apps as normal, and the companies trying to track you will appear here.")
        return
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(380.dp)
            .background(GK.Card, RoundedCornerShape(20.dp))
    ) {
        val w = maxWidth.value
        val h = 380f
        val bubbles = remember(totals, w) { packBubbles(totals.take(16), w, h) }
        val float = rememberInfiniteTransition(label = "float")
        val phase by float.animateFloat(
            initialValue = 0f,
            targetValue = (2 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)),
            label = "phase",
        )
        bubbles.forEachIndexed { i, b ->
            val grow = remember(b.name) { Animatable(0f) }
            LaunchedEffect(b.name) {
                delay(i * 70L)
                grow.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 220f))
            }
            val bob = sin(phase + i * 0.9f) * 3f
            Box(
                Modifier
                    .offset(x = (b.x - b.r).dp, y = (b.y - b.r + bob).dp)
                    .size((b.r * 2).dp)
                    .graphicsLayer {
                        scaleX = grow.value
                        scaleY = grow.value
                    }
                    .background(b.colour.copy(alpha = 0.22f), CircleShape)
                    .border(1.5.dp, b.colour, CircleShape)
                    .clickable { onTap(b.name) },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
                    Text(
                        b.name.substringBefore(" ("),
                        color = GK.Text,
                        fontSize = (9f + b.r / 9f).coerceAtMost(17f).sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = (11f + b.r / 9f).coerceAtMost(19f).sp,
                    )
                    if (b.r > 34f) Text("${b.count}", color = b.colour, fontSize = (9f + b.r / 12f).sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun CompanySheet(company: String, onClose: () -> Unit) {
    val apps = remember(company) { Stats.appsForCompany(company) }
    val described = remember(company) { TrackerInfo.describeCompany(company) }
    val total = apps.sumOf { it.second }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = GK.Panel,
        title = {
            Column {
                Text(company, color = GK.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(described?.first?.label ?: "Tracker", GK.Caution, GK.CautionDeep)
                    Pill("$total attempts this week", GK.Gold, GK.GoldDeep)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    described?.second ?: "A server Gatekeeper blocked. It isn't in the built-in guide yet.",
                    color = GK.Text, fontSize = 14.sp,
                )
                SheetLabel("What it typically collects")
                DataTypeChips(uk.co.bedroomcodestudios.gatekeeper.xray.DataTypes.forCompany(company, described?.first))
                Spacer(Modifier.height(14.dp))
                Text("APPS THAT CONTACTED IT", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                val top = apps.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                apps.take(8).forEach { (app, n) -> BarRow(app, n, top, GK.Gold) }
                TrackerTimeline(company, company)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = GK.Gold) } },
    )
}

// ---------------------------------------------------------------- App scores

fun gradeColours(grade: String): Pair<Color, Color> = when (grade) {
    "A" -> GK.Safe to GK.SafeDeep
    "B" -> Color(0xFF9BE15D) to Color(0xFF233512)
    "C" -> GK.Caution to GK.CautionDeep
    "D" -> Color(0xFFFF8A3D) to Color(0xFF3A1F0A)
    else -> GK.Danger to GK.DangerDeep
}

@Composable
fun GradeBadge(grade: String, size: Int = 40) {
    val (fg, bg) = gradeColours(grade)
    Box(
        Modifier
            .size(size.dp)
            .background(bg, CircleShape)
            .border(2.dp, fg, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(grade, color = fg, fontSize = (size * 0.45f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun AppScores(apps: List<AppSummary>, sleeping: Set<String>, onTap: (AppSummary) -> Unit, onPickSleep: () -> Unit) {
    Panel {
        Text("How nosy is each app?", color = GK.Text, fontWeight = FontWeight.SemiBold)
        Text(
            "Graded on how many tracking companies each app contacted in the last 7 days. A = none, F = 7 or more.",
            color = GK.Muted, fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPickSleep) { Text("Put an app to sleep…", color = GK.Text) }
    }
    if (apps.isEmpty()) {
        EmptyNote("No apps recorded yet. Turn the firewall on and use your phone as normal.")
        return
    }
    apps.forEachIndexed { i, a ->
        Reveal(if (i < 8) i else 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .background(GK.Card, RoundedCornerShape(14.dp))
                    .clickable { onTap(a) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GradeBadge(a.grade)
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(a.app, color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (a.companies.isEmpty()) "No trackers spotted"
                        else "${a.attempts} tracker attempts · ${a.companies.size} compan${if (a.companies.size == 1) "y" else "ies"}",
                        color = GK.Muted, fontSize = 12.sp,
                    )
                }
                if (a.pkg in sleeping) Pill("Asleep", GK.Muted, GK.Panel)
            }
        }
    }
}

@Composable
fun AppSheet(a: AppSummary, onClose: () -> Unit) {
    val sleeping by Store.sleepingApps.collectAsState()
    val firewallOn by Store.vpnRunning.collectAsState()
    val canSleep = a.pkg.isNotBlank() && a.app != "Android system" && a.app != "Unknown app"
    val asleep = a.pkg in sleeping
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = GK.Panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GradeBadge(a.grade, 52)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(a.app, color = GK.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text("Privacy grade, last 7 days", color = GK.Muted, fontSize = 12.sp)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (a.companies.isEmpty()) {
                    Text("No tracking companies spotted. Nice.", color = GK.Safe)
                } else {
                    Text("REPORTS TO", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                    val sorted = a.companies.entries.sortedByDescending { it.value }
                    val top = sorted.first().value.coerceAtLeast(1)
                    sorted.take(10).forEachIndexed { i, (c, n) -> BarRow(c, n, top, BubblePalette[i % BubblePalette.size]) }
                }
                AppProfile(a.app, a.pkg, a.companies)
                if (canSleep) {
                    Spacer(Modifier.height(10.dp))
                    ToggleRow(
                        "Put to sleep",
                        "Blocks all of this app's internet lookups, not just trackers. It will stop working online until you wake it." +
                            if (!firewallOn) " (Needs the firewall on.)" else "",
                        asleep,
                    ) { Store.setSleeping(a.pkg, it) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = GK.Gold) } },
    )
}

private data class InstalledApp(val label: String, val pkg: String)

@Composable
fun SleepPicker(onClose: () -> Unit) {
    val context = LocalContext.current
    val sleeping by Store.sleepingApps.collectAsState()
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.pkg != context.packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = GK.Panel,
        title = { Text("Put apps to sleep", color = GK.Text) },
        text = {
            val list = apps
            if (list == null) {
                Text("Loading apps…", color = GK.Muted)
            } else {
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    item {
                        Text(
                            "Sleeping apps can't look up any website while the firewall is on, so they stop sending data (and stop working online).",
                            color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    items(list) { app ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(app.label, color = GK.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Switch(
                                checked = app.pkg in sleeping,
                                onCheckedChange = { Store.setSleeping(app.pkg, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = GK.Night, checkedTrackColor = GK.Gold,
                                    uncheckedThumbColor = GK.Muted, uncheckedTrackColor = GK.Panel, uncheckedBorderColor = GK.Line,
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done", color = GK.Gold) } },
    )
}

// ---------------------------------------------------------------- Activity graph

@Composable
fun ActivityView(version: Int) {
    var day by remember { mutableIntStateOf(0) }
    val (blocked, allowed) = remember(version, day) { Stats.hourly(day) }
    val week = remember(version) { Stats.dailyBlocked(7) }
    val totalBlocked = blocked.sum()
    val busiest = (0 until 24).maxByOrNull { blocked[it] } ?: 0
    val overnight = (0 until 6).sumOf { blocked[it] }

    SegmentedTabs(listOf("Today", "Yesterday"), day) { day = it }
    Panel {
        Text("Tracker attempts by hour", color = GK.Text, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)) {
            LegendDot(GK.Gold, "Blocked")
            LegendDot(GK.Line, "Allowed")
        }
        key(day) { HourBars(blocked, allowed, highlightNow = day == 0) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            listOf("00", "06", "12", "18", "23").forEachIndexed { i, label ->
                Text(
                    label, color = GK.Muted, fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                    textAlign = when (i) { 0 -> TextAlign.Start; 4 -> TextAlign.End; else -> TextAlign.Center },
                )
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        InsightTile("Blocked", totalBlocked.toString(), Modifier.weight(1f))
        InsightTile("Busiest hour", if (totalBlocked == 0) "–" else "%02d:00".format(busiest), Modifier.weight(1f))
        InsightTile("While asleep", overnight.toString(), Modifier.weight(1f), sub = "00:00–06:00")
    }
    if (overnight > 0) {
        Text(
            "Your phone tried to contact trackers $overnight times between midnight and 6am, while you were probably asleep.",
            color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp),
        )
    }
    SectionLabel("Last 7 days")
    Panel { key(version) { DayBars(week) } }
}

@Composable
private fun HourBars(blocked: IntArray, allowed: IntArray, highlightNow: Boolean) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val maxV = (0 until 24).maxOf { blocked[it] + allowed[it] }.coerceAtLeast(1)
    val nowHour = java.time.LocalTime.now().hour
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(170.dp)
    ) {
        val slot = size.width / 24f
        val barW = slot * 0.7f
        val chartH = size.height
        for (h in 0 until 24) {
            val x = h * slot + (slot - barW) / 2f
            val aH = allowed[h].toFloat() / maxV * chartH * grow.value
            val bH = blocked[h].toFloat() / maxV * chartH * grow.value
            if (highlightNow && h == nowHour) {
                drawRoundRect(GK.Gold.copy(alpha = 0.08f), Offset(h * slot, 0f), Size(slot, chartH), CornerRadius(6f, 6f))
            }
            if (aH > 0f) drawRoundRect(GK.Line, Offset(x, chartH - aH), Size(barW, aH), CornerRadius(4f, 4f))
            if (bH > 0f) drawRoundRect(GK.Gold, Offset(x, chartH - aH - bH), Size(barW, bH), CornerRadius(4f, 4f))
        }
    }
}

@Composable
fun DayBars(week: List<Pair<String, Int>>) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val maxV = week.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Row(
        Modifier
            .fillMaxWidth()
            .height(140.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        week.forEachIndexed { i, (label, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$v", color = GK.Muted, fontSize = 10.sp, maxLines = 1)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((v.toFloat() / maxV * 90f * grow.value).coerceAtLeast(2f).dp)
                        .background(if (i == week.lastIndex) GK.Gold else GK.Gold.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                )
                Text(label, color = if (i == week.lastIndex) GK.Text else GK.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Small bits

@Composable
fun BarRow(label: String, value: Int, max: Int, colour: Color) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Row {
            Text(label, color = GK.Text, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$value", color = colour, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.fillMaxWidth().height(5.dp).background(GK.Card, RoundedCornerShape(3.dp))) {
            Box(
                Modifier
                    .fillMaxWidth((value.toFloat() / max).coerceIn(0.02f, 1f))
                    .height(5.dp)
                    .background(colour, RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun LegendDot(colour: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(colour, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(5.dp))
        Text(label, color = GK.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun InsightTile(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null) {
    Column(
        modifier
            .background(GK.Card, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Text(value, color = GK.Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = GK.Muted, fontSize = 12.sp)
        if (sub != null) Text(sub, color = GK.Muted, fontSize = 10.sp)
    }
}

@Composable
fun EmptyNote(text: String) {
    Text(text, color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
}

// ---------------------------------------------------------------- Never-filter (bypass) list

private val pinnedBypass = listOf(
    Store.ANDROID_AUTO to "Android Auto",
    "com.google.android.gms" to "Google Play services",
    "com.google.android.apps.maps" to "Google Maps",
    "com.waze" to "Waze",
    "com.spotify.music" to "Spotify",
)

@Composable
fun BypassPicker(onClose: () -> Unit) {
    val context = LocalContext.current
    val bypass by Store.bypassApps.collectAsState()
    val startSet = remember { Store.bypassApps.value }
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            fun installed(pkg: String) = try { pm.getApplicationInfo(pkg, 0); true } catch (e: Exception) { false }
            val pinned = pinnedBypass.filter { installed(it.first) }.map { InstalledApp(it.second, it.first) }
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val launchable = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.pkg != context.packageName && pinned.none { p -> p.pkg == it.pkg } }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
            pinned + launchable
        }
    }
    val close = {
        if (Store.bypassApps.value != startSet) Guards.restartFirewall(context)
        onClose()
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = GK.Panel,
        title = { Text("Never filter these apps", color = GK.Text) },
        text = {
            val list = apps
            if (list == null) {
                Text("Loading apps…", color = GK.Muted)
            } else {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    item {
                        Text(
                            "These apps skip the firewall completely, so nothing they do is blocked or logged. Use it for anything that won't connect while the firewall is on, like car, watch or banking apps.",
                            color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    items(list) { app ->
                        val recommended = app.pkg == Store.ANDROID_AUTO
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, color = GK.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (recommended) Text("Recommended: keeps the car connection working", color = GK.Safe, fontSize = 11.sp)
                                else if (pinnedBypass.any { it.first == app.pkg }) Text("Often used in the car", color = GK.Muted, fontSize = 11.sp)
                            }
                            Switch(
                                checked = app.pkg in bypass,
                                onCheckedChange = { Store.setBypass(app.pkg, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = GK.Night, checkedTrackColor = GK.Gold,
                                    uncheckedThumbColor = GK.Muted, uncheckedTrackColor = GK.Panel, uncheckedBorderColor = GK.Line,
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done", color = GK.Gold) } },
    )
}

// ---------------------------------------------------------------- Car Bluetooth picker

@Composable
fun CarPicker(onClose: () -> Unit) {
    val context = LocalContext.current
    val current by Store.carBluetooth.collectAsState()
    val perm = uk.co.bedroomcodestudios.gatekeeper.vpn.CarBluetooth.permission()
    var granted by remember {
        mutableStateOf(perm == null || context.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted = it }
    LaunchedEffect(Unit) { if (!granted && perm != null) launcher.launch(perm) }
    val devices = remember(granted) { if (granted) uk.co.bedroomcodestudios.gatekeeper.vpn.CarBluetooth.paired(context) else emptyList() }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = GK.Panel,
        title = { Text("Which one is your car?", color = GK.Text) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                item {
                    Text(
                        "When your phone connects to this Bluetooth, the firewall pauses straight away, before Android Auto starts. It comes back on when you leave the car.",
                        color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
                    )
                    if (!granted) {
                        Text("Gatekeeper needs the \"Nearby devices\" permission to see your paired Bluetooth devices.", color = GK.Caution, fontSize = 13.sp)
                        TextButton(onClick = { if (perm != null) launcher.launch(perm) }) { Text("Allow", color = GK.Gold) }
                    } else if (devices.isEmpty()) {
                        Text("No paired Bluetooth devices found.", color = GK.Muted)
                    }
                }
                items(devices) { d ->
                    val selected = current?.first == d.address
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (selected) GK.GoldDeep else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable {
                                Store.setCarBluetooth(d.address, d.name)
                                onClose()
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, color = GK.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (d.looksLikeCar) Text("Looks like a car", color = GK.Safe, fontSize = 11.sp)
                        }
                        if (selected) Text("Chosen", color = GK.Gold, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done", color = GK.Gold) } },
        dismissButton = if (current != null) {
            { TextButton(onClick = { Store.setCarBluetooth(null, null); onClose() }) { Text("Clear", color = GK.Muted) } }
        } else null,
    )
}
