package uk.co.bedroomcodestudios.gatekeeper.ui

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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.vpn.Category
import uk.co.bedroomcodestudios.gatekeeper.vpn.TrackerInfo
import uk.co.bedroomcodestudios.gatekeeper.xray.AppXray
import uk.co.bedroomcodestudios.gatekeeper.xray.DataType
import uk.co.bedroomcodestudios.gatekeeper.xray.DataTypes
import uk.co.bedroomcodestudios.gatekeeper.xray.NightOwl
import uk.co.bedroomcodestudios.gatekeeper.xray.Risk
import uk.co.bedroomcodestudios.gatekeeper.xray.SdkScanner
import uk.co.bedroomcodestudios.gatekeeper.xray.TrackerHit
import uk.co.bedroomcodestudios.gatekeeper.xray.TrackerLog

fun riskColour(r: Risk): Pair<Color, Color> = when (r) {
    Risk.HIGH -> GK.Danger to GK.DangerDeep
    Risk.MEDIUM -> GK.Caution to GK.CautionDeep
    Risk.LOW -> GK.Safe to GK.SafeDeep
}

fun categoryColour(c: Category): Color = when (c) {
    Category.ADVERTISING -> Color(0xFFFF7CB0)
    Category.ANALYTICS -> Color(0xFF5DA9FF)
    Category.ATTRIBUTION -> Color(0xFFB07CFF)
    Category.SESSION_RECORDING -> GK.Danger
    Category.DATA_BROKER -> Color(0xFFFF8A3D)
    Category.SOCIAL -> Color(0xFF4ED6D6)
    Category.CRASH -> GK.Safe
    Category.DEVICE_MAKER -> Color(0xFF9BE15D)
    else -> GK.Muted
}

fun hourLabel(h: Int): String = "%02d:00".format(h)

@Composable
fun SheetLabel(text: String) {
    Text(text.uppercase(), color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
}

/** "What it collects" as a grid of icon chips; tap one for the explanation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataTypeChips(types: List<DataType>) {
    if (types.isEmpty()) {
        Text("Nothing personal that Gatekeeper knows of.", color = GK.Muted, fontSize = 13.sp)
        return
    }
    var open by remember { mutableStateOf<DataType?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        types.forEachIndexed { i, t ->
            val (fg, bg) = riskColour(t.risk)
            val appear = remember { Animatable(0f) }
            LaunchedEffect(t) { kotlinx.coroutines.delay(i * 60L); appear.animateTo(1f, tween(300)) }
            Row(
                Modifier
                    .graphicsLayer { alpha = appear.value; translationY = (1f - appear.value) * 12f }
                    .background(bg, RoundedCornerShape(50))
                    .border(1.dp, if (open == t) fg else Color.Transparent, RoundedCornerShape(50))
                    .clickable { open = if (open == t) null else t }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, null, tint = fg, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(t.label, color = fg, fontSize = 12.sp)
            }
        }
    }
    open?.let { t ->
        Text("${t.label} · ${t.risk.label} risk: ${t.detail}", color = GK.Text, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}


/** 24 bars, gold for screen on, red for screen off. */
@Composable
fun HourStrip(on: IntArray, off: IntArray) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(on.sum() + off.sum()) { grow.snapTo(0f); grow.animateTo(1f, tween(700)) }
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        val labelH = 14f * density
        val h = size.height - labelH
        val max = (0 until 24).maxOf { on[it] + off[it] }.coerceAtLeast(1)
        val slot = size.width / 24f
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = GK.Muted.toArgb(); textSize = 9f * density; textAlign = android.graphics.Paint.Align.CENTER
        }
        for (i in 0 until 24) {
            val x = i * slot + slot * 0.15f
            val w = slot * 0.7f
            val onH = on[i].toFloat() / max * h * grow.value
            val offH = off[i].toFloat() / max * h * grow.value
            drawRoundRect(GK.Line, Offset(x, 0f), Size(w, h), CornerRadius(3f))
            if (offH > 0) drawRoundRect(GK.Danger, Offset(x, h - offH), Size(w, offH), CornerRadius(3f))
            if (onH > 0) drawRoundRect(GK.Gold, Offset(x, h - offH - onH), Size(w, onH), CornerRadius(3f))
            if (i % 6 == 0) drawIntoCanvas { it.nativeCanvas.drawText(hourLabel(i), x + w / 2, size.height - 2f, paint) }
        }
    }
    Row {
        Box(Modifier.size(8.dp).background(GK.Gold, RoundedCornerShape(2.dp)).align(Alignment.CenterVertically))
        Text(" Screen on   ", color = GK.Muted, fontSize = 11.sp)
        Box(Modifier.size(8.dp).background(GK.Danger, RoundedCornerShape(2.dp)).align(Alignment.CenterVertically))
        Text(" Screen off (phone in your pocket or asleep)", color = GK.Muted, fontSize = 11.sp)
    }
}

/** Timeline and habits for one tracker, from the last 7 days. */
@Composable
fun TrackerTimeline(company: String?, base: String) {
    var hits by remember(company, base) { mutableStateOf<List<TrackerHit>?>(null) }
    LaunchedEffect(company, base) { hits = withContext(Dispatchers.IO) { TrackerLog.forCompanyOrBase(company, base) } }
    val h = hits
    SheetLabel("Last 7 days")
    if (h == null) { Text("Loading…", color = GK.Muted, fontSize = 12.sp); return }
    if (h.isEmpty()) {
        Text("No attempts recorded yet. Gatekeeper started keeping a timeline in v1.6.", color = GK.Muted, fontSize = 12.sp)
        return
    }
    val off = h.count { it.screenOff }
    val gap = TrackerLog.typicalGapMinutes(h)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatChip("${h.size}", "attempts", GK.Gold, Modifier.weight(1f))
        StatChip("$off", "screen off", if (off > 0) GK.Danger else GK.Muted, Modifier.weight(1f))
        StatChip(gap?.let { if (it >= 60) "${it / 60}h" else "${it}m" } ?: "–", "check-in gap", GK.Text, Modifier.weight(1f))
    }
    if (gap != null && gap <= 30) {
        Text("Checks in roughly every $gap minutes, even when you're not using the app.", color = GK.Caution, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(8.dp))
    val (on, offArr) = remember(h) { TrackerLog.byHour(h) }
    HourStrip(on, offArr)
    SheetLabel("Apps that called it")
    val byApp = h.groupingBy { it.app }.eachCount().entries.sortedByDescending { it.value }
    val top = byApp.firstOrNull()?.value ?: 1
    byApp.take(8).forEach { (app, n) -> BarRow(app, n, top, GK.Gold) }
}

@Composable
fun StatChip(value: String, label: String, colour: Color, modifier: Modifier = Modifier) {
    Column(modifier.background(GK.Card, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text(value, color = colour, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = GK.Muted, fontSize = 11.sp, maxLines = 1)
    }
}

/** Per-app tracking profile: who it reports to, what they collect, what's built in. */
@Composable
fun AppProfile(app: String, pkg: String, companies: Map<String, Int>, showSdks: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val xrays by SdkScanner.results.collectAsState()
    val x = xrays[pkg]
    var scanning by remember { mutableStateOf(false) }
    var hits by remember(app, pkg) { mutableStateOf<List<TrackerHit>>(emptyList()) }
    LaunchedEffect(app, pkg) { hits = withContext(Dispatchers.IO) { TrackerLog.forApp(app, pkg) } }

    val categories = companies.keys.mapNotNull { c -> TrackerInfo.describeCompany(c)?.first?.let { c to it } }
    if (companies.isNotEmpty()) {
        val byCat = categories.groupBy({ it.second }, { it.first })
        SheetLabel("Shares with ${companies.size} compan${if (companies.size == 1) "y" else "ies"}")
        CategoryBar(byCat.mapValues { it.value.size })
        byCat.entries.sortedByDescending { it.value.size }.forEach { (cat, list) ->
            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(categoryColour(cat), CircleShape))
                Text("  ${list.size} ${cat.label.lowercase()}: ", color = GK.Text, fontSize = 12.sp)
                Text(list.joinToString(), color = GK.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    val sdkTypes = x?.sdks?.map { DataTypes.forCompany(it.company, it.category) } ?: emptyList()
    val netTypes = categories.map { DataTypes.forCompany(it.first, it.second) }
    val types = DataTypes.union(sdkTypes + netTypes)
    if (types.isNotEmpty()) {
        SheetLabel("What they typically collect")
        DataTypeChips(types)
    }

    if (showSdks) SheetLabel("Tracking kits built into the app")
    if (showSdks) when {
        scanning -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = GK.Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Text("  Looking inside the app…", color = GK.Muted, fontSize = 12.sp)
        }
        x == null -> TextButton(onClick = {
            scanning = true
            scope.launch { SdkScanner.scanOne(context, pkg); scanning = false }
        }, enabled = pkg.isNotBlank()) { Text("X-ray this app", color = GK.Gold) }
        x.sdks.isEmpty() -> Text("None found. Nice.", color = GK.Safe, fontSize = 13.sp)
        else -> SdkList(x)
    }

    val off = hits.count { it.screenOff }
    if (off > 0) {
        SheetLabel("While your screen was off")
        Text(
            "$off tracker attempt${if (off == 1) "" else "s"} this week happened with the screen off, so the app was working in the background.",
            color = GK.Caution, fontSize = 12.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SdkList(x: AppXray) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        x.sdks.sortedBy { it.category.ordinal }.forEach { s ->
            val c = categoryColour(s.category)
            Row(
                Modifier.background(c.copy(alpha = 0.15f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(c, CircleShape))
                Text("  ${s.name}", color = GK.Text, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun CategoryBar(counts: Map<Category, Int>) {
    val total = counts.values.sum().coerceAtLeast(1)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(counts) { grow.snapTo(0f); grow.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    Canvas(Modifier.fillMaxWidth().height(12.dp).padding(bottom = 2.dp)) {
        var x = 0f
        counts.entries.sortedByDescending { it.value }.forEach { (cat, n) ->
            val w = size.width * n / total * grow.value
            drawRoundRect(categoryColour(cat), Offset(x, 0f), Size((w - 2f).coerceAtLeast(0f), size.height), CornerRadius(5f))
            x += w
        }
    }
}

// ---------------------------------------------------------------- X-ray tab

@Composable
fun XrayView() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val results by SdkScanner.results.collectAsState()
    val lastFull by SdkScanner.lastFullScan.collectAsState()
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var current by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<AppXray?>(null) }
    var owls by remember { mutableStateOf<List<NightOwl>?>(null) }
    LaunchedEffect(Unit) {
        SdkScanner.init(context)
        owls = withContext(Dispatchers.IO) { TrackerLog.nightOwls() }
    }

    fun scan() {
        if (scanning) return
        scanning = true
        scope.launch {
            SdkScanner.scanAll(context) { d, t, name -> progress = if (t == 0) 1f else d.toFloat() / t; current = name }
            scanning = false
        }
    }

    Text(
        "Gatekeeper looks inside each app's code for tracking kits built in by the developer. These can collect data even if the firewall hasn't caught them yet.",
        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp),
    )
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            XrayIcon(scanning)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        scanning -> "X-raying… ${(progress * 100).toInt()}%"
                        results.isEmpty() -> "X-ray your apps"
                        else -> "${results.size} apps checked"
                    },
                    color = GK.Text, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (scanning) current else "Knows ${SdkScanner.signatureCount} tracking kits. Takes about a minute; runs on the phone.",
                    color = GK.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = { scan() }, enabled = !scanning,
                colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
            ) { Text(if (results.isEmpty()) "Scan" else "Rescan") }
        }
        if (scanning) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { progress }, color = GK.Gold, trackColor = GK.Night, modifier = Modifier.fillMaxWidth().height(5.dp))
        }
    }

    val withSdks = results.values.filter { it.sdks.isNotEmpty() }.sortedByDescending { it.sdks.size }
    if (results.isNotEmpty() && !scanning) {
        val allSdks = withSdks.flatMap { it.sdks }
        val common = allSdks.groupingBy { it.name }.eachCount().entries.sortedByDescending { it.value }.take(5)
        SectionLabel("What we found")
        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatChip("${withSdks.size}/${results.size}", "apps with trackers", GK.Gold, Modifier.weight(1f))
                StatChip("${allSdks.size}", "kits in total", GK.Caution, Modifier.weight(1f))
                StatChip("${withSdks.firstOrNull()?.sdks?.size ?: 0}", "most in one app", GK.Danger, Modifier.weight(1f))
            }
            if (common.isNotEmpty()) {
                SheetLabel("Most common")
                val top = common.first().value
                common.forEach { (name, n) -> BarRow("$name ($n apps)", n, top, GK.Gold) }
            }
            if (lastFull > 0) Text(
                "Last full X-ray ${java.text.SimpleDateFormat("d/M/yy HH:mm", java.util.Locale.UK).format(java.util.Date(lastFull))}",
                color = GK.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
        withSdks.forEachIndexed { i, x ->
            Reveal(if (i < 8) i else 0) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .background(GK.Card, RoundedCornerShape(14.dp))
                        .clickable { open = x }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val n = x.sdks.size
                    val (fg, bg) = when { n >= 8 -> GK.Danger to GK.DangerDeep; n >= 4 -> GK.Caution to GK.CautionDeep; else -> GK.Safe to GK.SafeDeep }
                    Box(Modifier.size(38.dp).background(bg, CircleShape).border(2.dp, fg, CircleShape), contentAlignment = Alignment.Center) {
                        Text("$n", color = fg, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(x.label, color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(x.sdks.take(3).joinToString { it.name } + if (n > 3) " +${n - 3}" else "", color = GK.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val clean = results.size - withSdks.size
        if (clean > 0) Text("$clean apps had no tracking kits that Gatekeeper knows of.", color = GK.Safe, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
    }

    NightOwlsPanel(owls)
    open?.let { x -> XraySheet(x) { open = null } }
}

@Composable
private fun XrayIcon(active: Boolean) {
    val t = rememberInfiniteTransition(label = "xray")
    val sweep by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "sweep")
    Canvas(Modifier.size(52.dp)) {
        val pad = size.width * 0.18f
        drawRoundRect(GK.Line, Offset(pad, 0f), Size(size.width - pad * 2, size.height), CornerRadius(10f))
        drawRoundRect(GK.Panel, Offset(pad + 4f, 6f), Size(size.width - pad * 2 - 8f, size.height - 12f), CornerRadius(6f))
        for (i in 0 until 4) {
            val y = size.height * (0.25f + i * 0.15f)
            drawLine(GK.Muted.copy(alpha = 0.5f), Offset(pad + 10f, y), Offset(size.width - pad - 10f - (i % 2) * 14f, y), strokeWidth = 4f)
        }
        if (active) {
            val y = size.height * sweep
            drawLine(GK.Gold, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
            drawRect(GK.Gold.copy(alpha = 0.15f), Offset(0f, (y - 18f).coerceAtLeast(0f)), Size(size.width, 18f))
        }
    }
}

@Composable
private fun NightOwlsPanel(owls: List<NightOwl>?) {
    SectionLabel("Night owls")
    Panel {
        Text("Apps that contact trackers while your screen is off, e.g. overnight or in your pocket.", color = GK.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        when {
            owls == null -> Text("Loading…", color = GK.Muted, fontSize = 12.sp)
            owls.isEmpty() -> Text("None this week (needs the firewall on).", color = GK.Safe, fontSize = 13.sp)
            else -> {
                val top = owls.first().screenOff.coerceAtLeast(1)
                owls.take(8).forEach { o ->
                    Column(Modifier.padding(vertical = 5.dp)) {
                        Row {
                            Text(o.app, color = GK.Text, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${o.screenOff} in the dark", color = GK.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(3.dp))
                        Box(Modifier.fillMaxWidth().height(6.dp).background(GK.Night, RoundedCornerShape(3.dp))) {
                            Box(Modifier.fillMaxWidth(o.screenOff.toFloat() / top).height(6.dp).background(GK.Danger, RoundedCornerShape(3.dp)))
                        }
                        Text(
                            "Busiest around ${hourLabel(o.busiestHour)} · ${o.companies.take(3).joinToString()}${if (o.companies.size > 3) " +${o.companies.size - 3}" else ""}",
                            color = GK.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun XraySheet(x: AppXray, onClose: () -> Unit) {
    val summary = remember(x.pkg) { Stats.appSummaries(7).firstOrNull { it.pkg == x.pkg || it.app == x.label } }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = GK.Panel,
        title = {
            Column {
                Text(x.label, color = GK.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text("${x.sdks.size} tracking kit${if (x.sdks.size == 1) "" else "s"} built in", color = GK.Muted, fontSize = 12.sp)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SdkList(x)
                AppProfile(x.label, x.pkg, summary?.companies ?: emptyMap(), showSdks = false)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = GK.Gold) } },
    )
}
