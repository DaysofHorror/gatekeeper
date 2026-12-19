package uk.co.bedroomcodestudios.gatekeeper.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uk.co.bedroomcodestudios.gatekeeper.data.RoomReading
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.wifi.DeviceKind
import uk.co.bedroomcodestudios.gatekeeper.wifi.DeviceWatch
import uk.co.bedroomcodestudios.gatekeeper.wifi.House
import uk.co.bedroomcodestudios.gatekeeper.wifi.NetDevice
import uk.co.bedroomcodestudios.gatekeeper.wifi.NetworkScanner
import uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSample
import uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSampler

@Composable
fun WifiScreen(viewState: MutableIntState) {
    val context = LocalContext.current
    val view = viewState.intValue
    var current by remember { mutableStateOf<WifiSample?>(null) }
    val history = remember { mutableStateListOf<Int>() }

    // Read the signal twice a second while this screen is open.
    LaunchedEffect(Unit) {
        while (isActive) {
            val s = WifiSampler.read(context)
            current = s
            if (s != null) {
                history.add(s.rssi)
                if (history.size > 120) history.removeAt(0)
            }
            delay(500)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        ScreenTitle("Wi-Fi", "Signal around the house and what's on your network")
        ConnectionCard(current)
        SegmentedTabs(listOf("House", "Live", "Devices", "Check-up"), view) { viewState.intValue = it }
        when (view) {
            0 -> HouseSection(current)
            1 -> LiveSection(current, history)
            2 -> DevicesSection()
            else -> RouterCheckSection(current)
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- Connection card

@Composable
private fun ConnectionCard(s: WifiSample?) {
    val context = LocalContext.current
    var hasLocation by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasLocation = it }
    val gateway = remember { WifiSampler.gatewayIp(context) }

    Row(
        Modifier
            .fillMaxWidth()
            .background(GK.Panel, RoundedCornerShape(20.dp))
            .border(1.dp, GK.Line, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SignalBars(s?.rssi)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (s == null) {
                Text("Not connected to Wi-Fi", color = GK.Danger, fontWeight = FontWeight.SemiBold)
                Text("Connect to your home Wi-Fi to use these tools.", color = GK.Muted, fontSize = 13.sp)
            } else {
                Text(s.ssid ?: "Your Wi-Fi", color = GK.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${s.rssi} dBm · ${WifiSampler.label(s.rssi)} · ${WifiSampler.band(s.frequencyMhz)} · ${s.linkMbps} Mbps",
                    color = GK.Muted, fontSize = 13.sp,
                )
                if (s.ssid == null && !hasLocation) {
                    Text(
                        "Show network name",
                        color = GK.Gold, fontSize = 12.sp,
                        modifier = Modifier.clickable { locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION) }.padding(top = 2.dp),
                    )
                }
            }
        }
        if (gateway != null) {
            TextButton(onClick = {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$gateway"))) } catch (e: Exception) {}
            }) { Text("Router", color = GK.Gold, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun SignalBars(rssi: Int?) {
    val q = if (rssi == null) 0 else WifiSampler.quality(rssi)
    val colour = WifiSampler.colour(rssi)
    val anim by animateFloatAsState(q / 100f, tween(400), label = "bars")
    Canvas(Modifier.size(40.dp)) {
        val barW = size.width / 5.5f
        for (i in 0 until 4) {
            val h = size.height * (0.3f + 0.7f * (i + 1) / 4f)
            val on = anim >= (i + 1) / 4f - 0.12f
            drawRoundRect(
                if (on) colour else GK.Line,
                topLeft = Offset(i * barW * 1.45f, size.height - h),
                size = androidx.compose.ui.geometry.Size(barW, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
            )
        }
    }
}

// ---------------------------------------------------------------- House map

@Composable
private fun HouseSection(current: WifiSample?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val readings by Store.roomReadings.collectAsState()
    var selected by remember { mutableStateOf<String?>(null) }
    var apart by remember { mutableStateOf(true) }
    var measuring by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var liveValue by remember { mutableStateOf<Int?>(null) }

    fun measure(roomId: String) {
        if (measuring) return
        measuring = true
        progress = 0f
        scope.launch {
            val values = mutableListOf<Int>()
            var last: WifiSample? = null
            repeat(40) { i ->
                WifiSampler.read(context)?.let { values += it.rssi; last = it; liveValue = it.rssi }
                progress = (i + 1) / 40f
                delay(250)
            }
            val l = last
            if (values.isNotEmpty() && l != null) {
                Store.saveRoomReading(
                    roomId,
                    RoomReading(
                        avg = values.average().toInt(), min = values.min(), max = values.max(),
                        time = System.currentTimeMillis(), band = WifiSampler.band(l.frequencyMhz), linkMbps = l.linkMbps,
                    ),
                )
            }
            measuring = false
            liveValue = null
        }
    }

    Text(
        "Walk into a room, tap it on the house, then press Measure. Gatekeeper takes 40 readings over 10 seconds and shades the room.",
        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp),
    )
    Box(
        Modifier
            .fillMaxWidth()
            .background(GK.Card, RoundedCornerShape(20.dp))
    ) {
        HouseMap3D(readings, selected, measuring, apart) { if (!measuring) selected = it }
        Row(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            TextButton(onClick = { apart = !apart }) {
                Text(if (apart) "Stack floors" else "Pull apart", color = GK.Gold, fontSize = 12.sp)
            }
        }
        Text(
            if (apart) "Upstairs  ↑\nDownstairs ↓" else "",
            color = GK.Muted, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
        )
    }
    Legend()

    // Room picker
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        House.rooms.forEach { room ->
            val isSel = room.id == selected
            val r = readings[room.id]
            Row(
                Modifier
                    .background(if (isSel) GK.GoldDeep else GK.Card, RoundedCornerShape(50))
                    .border(1.dp, if (isSel) GK.Gold else GK.Line, RoundedCornerShape(50))
                    .clickable(enabled = !measuring) { selected = room.id }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(9.dp).background(WifiSampler.colour(r?.avg), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(room.name, color = GK.Text, fontSize = 13.sp)
            }
        }
    }

    val room = selected?.let { House.byId(it) }
    if (room != null) {
        val r = readings[room.id]
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(room.name, color = GK.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(if (room.floor == 0) "Downstairs" else "Upstairs", color = GK.Muted, fontSize = 12.sp)
                }
                if (r != null) Pill(WifiSampler.label(r.avg), WifiSampler.colour(r.avg), GK.Panel)
            }
            Spacer(Modifier.height(8.dp))
            if (measuring) {
                Text(
                    "Measuring… ${liveValue?.let { "$it dBm" } ?: ""}",
                    color = GK.Gold, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress }, color = GK.Gold, trackColor = GK.Night,
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                )
                Text("Hold the phone normally and stay in the room.", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            } else {
                if (r != null) {
                    Text("Average ${r.avg} dBm  (range ${r.min} to ${r.max})", color = GK.Text)
                    Text("${r.band} · ${r.linkMbps} Mbps link", color = GK.Muted, fontSize = 13.sp)
                    Text(WifiSampler.advice(r.avg), color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { measure(room.id) },
                        enabled = current != null,
                        colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
                    ) { Text(if (r == null) "Measure here (10 s)" else "Measure again") }
                    if (r != null) {
                        TextButton(onClick = { Store.saveRoomReading(room.id, null) }) { Text("Clear", color = GK.Muted) }
                    }
                }
            }
        }
    }

    HouseSummary(readings)
}

@Composable
private fun Legend() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        listOf(-50 to "Excellent", -60 to "Good", -72 to "Fair", -80 to "Weak", -90 to "Very weak").forEach { (v, l) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(WifiSampler.colour(v), RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(4.dp))
                Text(l, color = GK.Muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun HouseSummary(readings: Map<String, RoomReading>) {
    if (readings.isEmpty()) return
    val named = readings.mapNotNull { (id, r) -> House.byId(id)?.let { it to r } }
    val best = named.maxByOrNull { it.second.avg } ?: return
    val worst = named.minByOrNull { it.second.avg } ?: return
    val upstairsWeak = named.filter { it.first.floor == 1 && it.second.avg < -72 }
    val anyFiveGhzWeak = named.any { it.second.band == "5 GHz" && it.second.avg < -75 }

    SectionLabel("What this means")
    Panel {
        Text("Best: ${best.first.name} (${best.second.avg} dBm)", color = GK.Safe, fontWeight = FontWeight.Medium)
        Text("Worst: ${worst.first.name} (${worst.second.avg} dBm)", color = WifiSampler.colour(worst.second.avg), fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        val tips = buildList {
            if (upstairsWeak.isNotEmpty()) add(
                "Upstairs is weak in ${upstairsWeak.joinToString { it.first.name.lowercase() }}. Brick walls and floors in terraces block Wi-Fi. " +
                    "A mesh point or extender on the landing usually fixes this."
            )
            if (worst.first.id == "kitchen" || worst.first.id == "bath") add(
                "The back extension is furthest from the front-room router and has an extra outside wall in the way. Signal drops there in most terraces."
            )
            if (anyFiveGhzWeak) add(
                "Some weak rooms are on 5 GHz, which is faster but doesn't pass through walls well. Phones normally switch to 2.4 GHz when 5 GHz gets too weak."
            )
            if (best.second.avg - worst.second.avg > 25) add(
                "There's a big difference between rooms. Moving the router higher (on a shelf, not the floor or behind the TV) and more central can help."
            )
            if (isEmpty()) add("Signal is decent everywhere you've measured. Nice!")
        }
        tips.forEach {
            Row(Modifier.padding(vertical = 3.dp)) {
                Text("•  ", color = GK.Gold)
                Text(it, color = GK.Text, fontSize = 13.sp)
            }
        }
        TextButton(onClick = { Store.clearRoomReadings() }) { Text("Clear all readings", color = GK.Muted) }
    }
}

// ---------------------------------------------------------------- Live graph + radar

@Composable
private fun LiveSection(current: WifiSample?, history: SnapshotStateList<Int>) {
    var soundOn by remember { mutableStateOf(false) }
    val peak = history.maxOrNull()
    val trough = history.minOrNull()
    val avg = if (history.isEmpty()) null else history.average().toInt()

    Panel {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(current?.rssi?.toString() ?: "–", color = WifiSampler.colour(current?.rssi), fontSize = 44.sp, fontWeight = FontWeight.Bold)
            Text(" dBm", color = GK.Muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
            Spacer(Modifier.weight(1f))
            Text(current?.let { WifiSampler.label(it.rssi) } ?: "", color = GK.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
        }
        Text("Last 60 seconds", color = GK.Muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        LiveGraph(history)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            MiniValue("Peak", peak, Modifier.weight(1f))
            MiniValue("Average", avg, Modifier.weight(1f))
            MiniValue("Trough", trough, Modifier.weight(1f))
        }
        TextButton(onClick = { history.clear() }) { Text("Reset graph", color = GK.Gold) }
    }

    SectionLabel("Signal radar")
    Panel {
        Text(
            "Walk around slowly. The sweep spins faster and the ticks speed up as the signal gets stronger, so you can find the best spot for a TV, console or laptop.",
            color = GK.Muted, fontSize = 13.sp,
        )
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            GeigerRadar(current?.rssi, soundOn)
        }
        ToggleRow("Ticking sound", "Like a Geiger counter: faster ticks = stronger signal", soundOn) { soundOn = it }
    }
}

@Composable
private fun MiniValue(label: String, value: Int?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(GK.Panel, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Text(value?.let { "$it" } ?: "–", color = WifiSampler.colour(value), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = GK.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun LiveGraph(history: List<Int>) {
    val top = -30f
    val bottom = -95f
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(200.dp)
    ) {
        val labelW = 34f * density
        val w = size.width - labelW
        val h = size.height
        fun yFor(v: Float) = ((top - v) / (top - bottom)).coerceIn(0f, 1f) * h

        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = GK.Muted.toArgb()
            textSize = 10f * density
        }
        // Coloured quality bands
        listOf(-30f to -55f, -55f to -67f, -67f to -75f, -75f to -82f, -82f to -95f).forEach { (a, b) ->
            drawRect(
                WifiSampler.colour(((a + b) / 2f).toInt()).copy(alpha = 0.06f),
                topLeft = Offset(labelW, yFor(a)),
                size = androidx.compose.ui.geometry.Size(w, yFor(b) - yFor(a)),
            )
        }
        listOf(-40, -50, -60, -70, -80, -90).forEach { v ->
            val y = yFor(v.toFloat())
            drawLine(GK.Line, Offset(labelW, y), Offset(size.width, y), strokeWidth = 1f)
            drawIntoCanvas { it.nativeCanvas.drawText("$v", 0f, y + 4f * density, labelPaint) }
        }
        if (history.size < 2) return@Canvas

        val step = w / 119f
        val startX = labelW + w - (history.size - 1) * step
        val pts = history.mapIndexed { i, v -> Offset(startX + i * step, yFor(v.toFloat())) }

        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val mx = (p0.x + p1.x) / 2f
                cubicTo(mx, p0.y, mx, p1.y, p1.x, p1.y)
            }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(pts.last().x, h)
            lineTo(pts.first().x, h)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(GK.Gold.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(line, GK.Gold, style = Stroke(width = 3f * density / 1.5f, cap = StrokeCap.Round))

        // Peak and trough markers
        val maxI = history.indices.maxByOrNull { history[it] } ?: 0
        val minI = history.indices.minByOrNull { history[it] } ?: 0
        val markPaint = android.graphics.Paint(labelPaint).apply { textSize = 11f * density; isFakeBoldText = true }
        listOf(Triple(maxI, GK.Safe, "Peak"), Triple(minI, GK.Danger, "Trough")).forEach { (i, c, label) ->
            val p = pts[i]
            drawCircle(c, radius = 5f * density / 1.5f, center = p)
            drawCircle(GK.Night, radius = 2f * density / 1.5f, center = p)
            markPaint.color = c.toArgb()
            val text = "$label ${history[i]}"
            val tx = (p.x - markPaint.measureText(text) / 2f).coerceIn(labelW, size.width - markPaint.measureText(text))
            val ty = if (label == "Peak") (p.y - 10f).coerceAtLeast(14f * density) else (p.y + 18f * density).coerceAtMost(h - 2f)
            drawIntoCanvas { it.nativeCanvas.drawText(text, tx, ty, markPaint) }
        }
        // Live point
        val last = pts.last()
        drawCircle(GK.Gold.copy(alpha = 0.3f), radius = 9f * density / 1.5f, center = last)
        drawCircle(GK.Gold, radius = 4f * density / 1.5f, center = last)
    }
}

@Composable
private fun GeigerRadar(rssi: Int?, soundOn: Boolean) {
    val quality = if (rssi == null) 0 else WifiSampler.quality(rssi)
    val q by rememberUpdatedState(quality)
    val sound by rememberUpdatedState(soundOn)
    val colour = WifiSampler.colour(rssi)
    var angle by remember { mutableFloatStateOf(0f) }
    var blip by remember { mutableFloatStateOf(0f) }

    // Sweep speed follows signal strength: 0.4 to 2.2 turns per second.
    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { t ->
                if (lastNanos != 0L) {
                    val dt = (t - lastNanos) / 1_000_000_000f
                    angle = (angle + dt * 360f * (0.4f + 1.8f * q / 100f)) % 360f
                    blip = (blip - dt * 3f).coerceAtLeast(0f)
                }
                lastNanos = t
            }
        }
    }

    // Ticks: every 1.6 s when weak, down to every 0.12 s when excellent.
    val tone = remember { try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (e: Exception) { null } }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    LaunchedEffect(Unit) {
        while (isActive) {
            val interval = (1600 - q * 15).coerceAtLeast(120)
            delay(interval.toLong())
            if (q > 0) {
                blip = 1f
                if (sound) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 25)
            }
        }
    }
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(230.dp)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(colour.copy(alpha = 0.07f + 0.12f * blip), radius = r, center = c)
            for (i in 1..4) drawCircle(colour.copy(alpha = 0.28f), radius = r * i / 4f, center = c, style = Stroke(1.5f))
            drawLine(colour.copy(alpha = 0.2f), Offset(c.x - r, c.y), Offset(c.x + r, c.y))
            drawLine(colour.copy(alpha = 0.2f), Offset(c.x, c.y - r), Offset(c.x, c.y + r))
            rotate(angle, pivot = c) {
                drawArc(
                    brush = Brush.sweepGradient(0f to Color.Transparent, 0.75f to Color.Transparent, 1f to colour.copy(alpha = 0.7f), center = c),
                    startAngle = -90f, sweepAngle = 90f, useCenter = true,
                )
                drawLine(colour, c, Offset(c.x + r, c.y), strokeWidth = 3f)
            }
            // Strength ring
            drawArc(
                colour, startAngle = -90f, sweepAngle = 360f * quality / 100f, useCenter = false,
                topLeft = Offset(c.x - r + 6f, c.y - r + 6f), size = androidx.compose.ui.geometry.Size(r * 2 - 12f, r * 2 - 12f),
                style = Stroke(8f, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$quality%", color = GK.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(rssi?.let { "$it dBm" } ?: "No Wi-Fi", color = GK.Muted, fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------- Devices

@Composable
private fun DevicesSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val known by Store.knownDevices.collectAsState()
    val knownIps by Store.knownIps.collectAsState()
    val knownNames by Store.knownNames.collectAsState()
    var devices by remember { mutableStateOf<List<NetDevice>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var done by remember { mutableIntStateOf(0) }
    var firstScan by remember { mutableStateOf(known.isEmpty()) }

    fun scan() {
        if (scanning) return
        scanning = true
        done = 0
        scope.launch {
            val result = NetworkScanner.scan(context) { d, _, list ->
                done = d
                devices = list
            }
            devices = result
            scanning = false
            DeviceWatch.remember(result)
            firstScan = false
        }
    }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadarSweep(active = scanning, color = if (scanning) GK.Gold else GK.Muted, size = 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        scanning -> "Scanning… ${(done * 100 / 254)}%"
                        devices.isEmpty() -> "Find what's on your Wi-Fi"
                        else -> "${devices.size} devices found"
                    },
                    color = GK.Text, fontWeight = FontWeight.SemiBold,
                )
                Text("Takes about 15 seconds.", color = GK.Muted, fontSize = 13.sp)
            }
            Button(
                onClick = { scan() },
                enabled = !scanning,
                colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
            ) { Text(if (devices.isEmpty()) "Scan" else "Rescan") }
        }
        if (scanning) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { done / 254f }, color = GK.Gold, trackColor = GK.Night, modifier = Modifier.fillMaxWidth().height(5.dp))
        }
    }

    DeviceAlertsPanel()

    val newOnes = if (firstScan || scanning) emptyList() else devices.filter { DeviceWatch.isNew(it, knownIps, knownNames) }
    if (newOnes.isNotEmpty()) {
        Panel {
            Text("${newOnes.size} new device${if (newOnes.size > 1) "s" else ""} since last scan", color = GK.Caution, fontWeight = FontWeight.SemiBold)
            Text("If you don't recognise one, check your router's device list and change your Wi-Fi password.", color = GK.Muted, fontSize = 13.sp)
        }
    }

    devices.forEachIndexed { i, d ->
        Reveal(if (i < 10) i else 0) {
            DeviceRow(d, isNew = !firstScan && DeviceWatch.isNew(d, knownIps, knownNames))
        }
    }

    if (devices.isNotEmpty() && !scanning) {
        Text(
            "Phones and laptops often hide from scans for privacy, so a few may be missing. Your router's own device list is the complete record.",
            color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(8.dp),
        )
    }
}

@Composable
private fun DeviceRow(d: NetDevice, isNew: Boolean) {
    val icon: ImageVector = when (d.kind) {
        DeviceKind.ROUTER -> Icons.Outlined.Router
        DeviceKind.PHONE -> Icons.Outlined.Smartphone
        DeviceKind.TV -> Icons.Outlined.Tv
        DeviceKind.CAST -> Icons.Outlined.Cast
        DeviceKind.SPEAKER -> Icons.Outlined.Speaker
        DeviceKind.PRINTER -> Icons.Outlined.Print
        DeviceKind.COMPUTER -> Icons.Outlined.Computer
        DeviceKind.SMART_HOME -> Icons.Outlined.Home
        DeviceKind.CONSOLE -> Icons.Outlined.SportsEsports
        DeviceKind.UNKNOWN -> Icons.Outlined.DevicesOther
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(GK.Card, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(if (d.kind == DeviceKind.ROUTER || d.isMe) GK.GoldDeep else GK.Panel, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = d.kind.label, tint = if (d.kind == DeviceKind.ROUTER || d.isMe) GK.Gold else GK.Text)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(d.name, color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${d.kind.label} · ${d.details}", color = GK.Muted, fontSize = 12.sp, maxLines = 2)
        }
        if (isNew) Pill("New", GK.Caution, GK.CautionDeep)
    }
}

// ---------------------------------------------------------------- New device alerts

@Composable
private fun DeviceAlertsPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by Store.deviceWatch.collectAsState()
    var checking by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<String?>(null) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun turnOn() {
        val gw = WifiSampler.gatewayIp(context) ?: ""
        Store.updateDeviceWatch { it.copy(enabled = true, homeGateway = gw) }
        DeviceWatch.schedule(context)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        // Learn what's normal straight away, so the first background check has something to compare with.
        if (Store.knownIps.value.isEmpty()) scope.launch { checking = true; DeviceWatch.check(context); checking = false }
    }

    SectionLabel("New device alerts")
    Panel {
        ToggleRow(
            "Tell me when something new joins",
            "Scans your home Wi-Fi in the background and sends a notification for any device it hasn't seen before.",
            settings.enabled,
        ) { on ->
            if (on) turnOn() else {
                Store.updateDeviceWatch { it.copy(enabled = false) }
                DeviceWatch.schedule(context)
            }
        }
        if (settings.enabled) {
            Text("How often", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DeviceWatch.intervals.forEach { (mins, label) ->
                    val sel = settings.intervalMinutes == mins
                    Text(
                        label, color = if (sel) GK.Night else GK.Text, fontSize = 12.sp,
                        modifier = Modifier
                            .background(if (sel) GK.Gold else GK.Card, RoundedCornerShape(50))
                            .clickable {
                                Store.updateDeviceWatch { it.copy(intervalMinutes = mins) }
                                DeviceWatch.schedule(context)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
            val last = settings.lastCheck
            Text(
                if (last == 0L) "No background check yet."
                else "Last check: ${java.text.SimpleDateFormat("d/M/yy HH:mm", java.util.Locale.UK).format(java.util.Date(last))} · ${settings.lastCount} devices",
                color = GK.Muted, fontSize = 12.sp,
            )
            Text(
                "Only runs on your home Wi-Fi (router ${settings.homeGateway.ifBlank { "unknown" }}) and only on Wi-Fi, never mobile data. Android may delay checks a little to save battery.",
                color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
            )
            lastResult?.let { Text(it, color = GK.Gold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(enabled = !checking, onClick = {
                    scope.launch {
                        checking = true
                        val fresh = DeviceWatch.check(context)
                        lastResult = if (fresh.isEmpty()) "Checked: nothing new." else "Found ${fresh.size} new: ${fresh.joinToString { it.name }}"
                        checking = false
                    }
                }) { Text(if (checking) "Checking…" else "Check now", color = GK.Gold) }
                TextButton(onClick = {
                    Store.updateDeviceWatch { it.copy(homeGateway = WifiSampler.gatewayIp(context) ?: "") }
                    lastResult = "This Wi-Fi is now set as home."
                }) { Text("This is home", color = GK.Muted) }
                TextButton(onClick = {
                    Store.forgetDevices()
                    lastResult = "Forgotten. The next scan becomes the new normal."
                }) { Text("Forget all", color = GK.Muted) }
            }
        }
    }
}
