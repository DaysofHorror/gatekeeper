package uk.co.bedroomcodestudios.gatekeeper.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.widget.Toast
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.co.bedroomcodestudios.gatekeeper.data.SpeedResult
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.wifi.LatencyResult
import uk.co.bedroomcodestudios.gatekeeper.wifi.Neighbour
import uk.co.bedroomcodestudios.gatekeeper.wifi.RouterCheck
import uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSample
import uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSampler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

private val ukDate = SimpleDateFormat("d/M/yy HH:mm", Locale.UK)

private enum class Step(val label: String) {
    ROUTER("Router response"), INTERNET("Internet response"), DOWN("Download speed"), UP("Upload speed"), DONE("Done")
}

@Composable
fun RouterCheckSection(current: WifiSample?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val history by Store.speedHistory.collectAsState()

    var step by remember { mutableStateOf<Step?>(null) }
    var gaugeValue by remember { mutableStateOf(0.0) }
    var gaugeLabel by remember { mutableStateOf("Mbps") }
    var router by remember { mutableStateOf<LatencyResult?>(null) }
    var internet by remember { mutableStateOf<LatencyResult?>(null) }
    var down by remember { mutableStateOf<Double?>(null) }
    var up by remember { mutableStateOf<Double?>(null) }
    var liveMs by remember { mutableStateOf<List<Int>>(emptyList()) }
    val running = step != null && step != Step.DONE

    fun run() {
        if (running) return
        router = null; internet = null; down = null; up = null
        scope.launch {
            val gateway = WifiSampler.gatewayIp(context)
            step = Step.ROUTER
            gaugeLabel = "ms"
            router = gateway?.let { gw ->
                RouterCheck.latency("Router", gw, listOf(80, 443, 53, 8080, 8443)) { liveMs = it; gaugeValue = it.lastOrNull()?.toDouble() ?: 0.0 }
            }
            step = Step.INTERNET
            internet = RouterCheck.latency("Internet", "1.1.1.1", listOf(443, 53, 80)) { liveMs = it; gaugeValue = it.lastOrNull()?.toDouble() ?: 0.0 }
            liveMs = emptyList()
            step = Step.DOWN
            gaugeLabel = "Mbps down"
            gaugeValue = 0.0
            down = RouterCheck.download { gaugeValue = it }
            step = Step.UP
            gaugeLabel = "Mbps up"
            gaugeValue = 0.0
            up = RouterCheck.upload { gaugeValue = it }
            gaugeValue = down ?: 0.0
            gaugeLabel = "Mbps down"
            step = Step.DONE
            Store.addSpeedResult(
                SpeedResult(
                    System.currentTimeMillis(), down ?: 0.0, up ?: 0.0,
                    router?.avg, internet?.avg, WifiSampler.read(context)?.rssi,
                )
            )
        }
    }

    Text(
        "Tests how quickly your router answers, how fast your broadband is, and which Wi-Fi channel is clearest. Uses Cloudflare's free public speed test.",
        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp),
    )

    Panel {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SpeedGauge(gaugeValue, gaugeLabel, isMs = gaugeLabel == "ms", active = running)
        }
        StepList(step)
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { run() },
            enabled = !running && current != null,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
        ) { Text(if (running) "Testing… (about 25 s)" else if (step == Step.DONE) "Run again" else "Run check-up") }
        if (current == null) {
            Text("Connect to your Wi-Fi first.", color = GK.Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        } else {
            Text("Uses roughly 20–150 MB of Wi-Fi data, depending on your broadband speed.", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }

    if (router != null || internet != null || down != null) {
        SectionLabel("Results")
        val score = RouterCheck.overallScore(router, internet, down, current?.rssi)
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScoreRing(if (step == Step.DONE) score else 0)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            step != Step.DONE -> "Checking…"
                            score >= 80 -> "Your connection is in great shape"
                            score >= 60 -> "Your connection is decent"
                            score >= 40 -> "Room for improvement"
                            else -> "Your connection is struggling"
                        },
                        color = GK.Text, fontWeight = FontWeight.SemiBold,
                    )
                    down?.let { Text(RouterCheck.speedVerdict(it), color = GK.Muted, fontSize = 13.sp) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
            ResultTile("Download", down?.let { fmtMbps(it) }, "Mbps", Modifier.weight(1f), speedColour(down))
            ResultTile("Upload", up?.let { fmtMbps(it) }, "Mbps", Modifier.weight(1f), speedColour(up?.times(3)))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            LatencyTile(router, "Router", Modifier.weight(1f))
            LatencyTile(internet, "Internet", Modifier.weight(1f))
        }
        if (step == Step.DONE) LatencyTips(router, internet, down, current)
    }

    if (history.isNotEmpty()) {
        var showAll by remember { mutableStateOf(false) }
        SectionLabel("Past check-ups (${history.size})")
        Panel {
            SpeedHistoryChart(history.take(30).reversed())
            Spacer(Modifier.height(8.dp))
            val avgDown = history.map { it.downMbps }.average()
            val best = history.maxByOrNull { it.downMbps }!!
            Text(
                "Average ↓ ${fmtMbps(avgDown)} Mbps · Best ↓ ${fmtMbps(best.downMbps)} on ${ukDate.format(Date(best.time))}",
                color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp),
            )
            (if (showAll) history else history.take(6)).forEach { h ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ukDate.format(Date(h.time)), color = GK.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("↓ ${fmtMbps(h.downMbps)}  ↑ ${fmtMbps(h.upMbps)}", color = GK.Text, fontSize = 13.sp)
                    Text("  ${h.internetMs?.let { "$it ms" } ?: "–"}", color = GK.Muted, fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (history.size > 6) {
                    TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "Show fewer" else "Show all ${history.size}", color = GK.Gold)
                    }
                }
                TextButton(onClick = { exportCsv(context, history) }) { Text("Export CSV", color = GK.Gold) }
            }
        }
    }

    ChannelSection()
}

/**
 * Saves every check-up as a spreadsheet-friendly CSV in Downloads/Gatekeeper,
 * then opens the share sheet so it can go straight to email, Drive or the PC.
 */
private fun exportCsv(context: Context, history: List<SpeedResult>) {
    val day = SimpleDateFormat("d/M/yy", Locale.UK)
    val time = SimpleDateFormat("HH:mm", Locale.UK)
    val csv = buildString {
        append("Date,Time,Download (Mbps),Upload (Mbps),Router response (ms),Internet response (ms),Wi-Fi signal (dBm)\r\n")
        history.sortedBy { it.time }.forEach { h ->
            val d = Date(h.time)
            append(day.format(d)).append(',')
                .append(time.format(d)).append(',')
                .append(String.format(Locale.UK, "%.2f", h.downMbps)).append(',')
                .append(String.format(Locale.UK, "%.2f", h.upMbps)).append(',')
                .append(h.routerMs?.toString() ?: "").append(',')
                .append(h.internetMs?.toString() ?: "").append(',')
                .append(h.rssi?.toString() ?: "").append("\r\n")
        }
    }
    val stamp = SimpleDateFormat("d-M-yy HH-mm", Locale.UK).format(Date())
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, "Gatekeeper speed tests $stamp.csv")
        put(MediaStore.Downloads.MIME_TYPE, "text/csv")
        put(MediaStore.Downloads.RELATIVE_PATH, "Download/Gatekeeper")
    }
    try {
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("no uri")
        context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
        Toast.makeText(context, "Saved to Downloads/Gatekeeper (${history.size} tests)", Toast.LENGTH_SHORT).show()
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Gatekeeper speed tests")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share speed tests").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(context, "Couldn't save the CSV: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun fmtMbps(v: Double): String = when {
    v >= 100 -> "%.0f".format(v)
    v >= 10 -> "%.1f".format(v)
    else -> "%.2f".format(v)
}

private fun speedColour(v: Double?): Color = when {
    v == null -> GK.Muted
    v >= 40 -> GK.Safe
    v >= 15 -> Color(0xFF9BE15D)
    v >= 5 -> GK.Caution
    else -> GK.Danger
}

private fun msColour(ms: Int?): Color = when {
    ms == null -> GK.Muted
    ms <= 30 -> GK.Safe
    ms <= 60 -> Color(0xFF9BE15D)
    ms <= 100 -> GK.Caution
    else -> GK.Danger
}

// ---------------------------------------------------------------- Gauge

@Composable
private fun SpeedGauge(value: Double, label: String, isMs: Boolean, active: Boolean) {
    // Speeds use a log scale (1 → 1000 Mbps) so slow and fast lines both move the needle.
    val target = if (isMs) (value / 150.0).coerceIn(0.0, 1.0).toFloat()
    else if (value <= 0.0) 0f else (ln(1 + value) / ln(1001.0)).coerceIn(0.0, 1.0).toFloat()
    val frac by animateFloatAsState(target, spring(dampingRatio = 0.6f, stiffness = 60f), label = "needle")
    val shown by animateFloatAsState(value.toFloat(), tween(250), label = "num")
    val glow = rememberInfiniteTransition(label = "glow")
    val pulse by glow.animateFloat(0.3f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    val colour = if (isMs) msColour(value.toInt().takeIf { it > 0 }) else speedColour(value.takeIf { it > 0 })
    val ticks = if (isMs) listOf(0, 25, 50, 75, 100, 125, 150) else listOf(0, 5, 10, 25, 50, 100, 250, 500, 1000)

    Box(Modifier.size(260.dp, 200.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.width * 0.42f
            val c = Offset(size.width / 2f, size.height * 0.62f)
            val start = 150f
            val sweep = 240f
            val box = Size(r * 2, r * 2)
            val tl = Offset(c.x - r, c.y - r)
            drawArc(GK.Line, start, sweep, false, tl, box, style = Stroke(16f, cap = StrokeCap.Round))
            drawArc(
                Brush.sweepGradient(listOf(GK.Danger, GK.Caution, GK.Safe, GK.Safe, GK.Danger), center = c),
                start, sweep * frac, false, tl, box, style = Stroke(16f, cap = StrokeCap.Round),
            )
            if (active) drawArc(colour.copy(alpha = pulse * 0.35f), start, sweep * frac, false, tl, box, style = Stroke(34f, cap = StrokeCap.Round))

            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = GK.Muted.toArgb(); textSize = 10f * density; textAlign = android.graphics.Paint.Align.CENTER
            }
            ticks.forEach { t ->
                val f = if (isMs) t / 150f else (ln(1.0 + t) / ln(1001.0)).toFloat()
                val a = Math.toRadians((start + sweep * f).toDouble())
                val inner = Offset(c.x + (r - 18f) * cos(a).toFloat(), c.y + (r - 18f) * sin(a).toFloat())
                val outer = Offset(c.x + (r - 8f) * cos(a).toFloat(), c.y + (r - 8f) * sin(a).toFloat())
                drawLine(GK.Muted, inner, outer, strokeWidth = 2f)
                val lp = Offset(c.x + (r - 34f * density / 2.2f - 14f) * cos(a).toFloat(), c.y + (r - 34f * density / 2.2f - 14f) * sin(a).toFloat())
                drawIntoCanvas { it.nativeCanvas.drawText("$t", lp.x, lp.y + 4f * density, paint) }
            }
            // Needle
            val na = Math.toRadians((start + sweep * frac).toDouble())
            val tip = Offset(c.x + (r - 26f) * cos(na).toFloat(), c.y + (r - 26f) * sin(na).toFloat())
            drawLine(GK.Gold, c, tip, strokeWidth = 5f, cap = StrokeCap.Round)
            drawCircle(GK.Gold, 10f, c)
            drawCircle(GK.Night, 4f, c)
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (isMs) "${shown.toInt()}" else fmtMbps(shown.toDouble()),
                color = GK.Text, fontSize = 32.sp, fontWeight = FontWeight.Bold,
            )
            Text(label, color = GK.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun StepList(step: Step?) {
    val order = listOf(Step.ROUTER, Step.INTERNET, Step.DOWN, Step.UP)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        order.forEach { s ->
            val idx = order.indexOf(s)
            val curIdx = when (step) { null -> -1; Step.DONE -> 99; else -> order.indexOf(step) }
            val done = curIdx > idx
            val now = curIdx == idx
            val pulse = rememberInfiniteTransition(label = "step")
            val a by pulse.animateFloat(0.4f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "a")
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Box(
                    Modifier
                        .size(24.dp)
                        .background(
                            when { done -> GK.Safe; now -> GK.Gold.copy(alpha = a); else -> GK.Panel },
                            CircleShape,
                        )
                        .border(1.dp, if (done || now) Color.Transparent else GK.Line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) Icon(Icons.Outlined.Check, null, tint = GK.Night, modifier = Modifier.size(16.dp))
                    else Text("${idx + 1}", color = if (now) GK.Night else GK.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text(s.label, color = if (now) GK.Gold else GK.Muted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun ScoreRing(score: Int) {
    val anim by animateFloatAsState(score / 100f, tween(1200, easing = FastOutSlowInEasing), label = "score")
    val colour = when { score >= 80 -> GK.Safe; score >= 60 -> Color(0xFF9BE15D); score >= 40 -> GK.Caution; else -> GK.Danger }
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawArc(GK.Line, -90f, 360f, false, style = Stroke(7f))
            drawArc(colour, -90f, 360f * anim, false, style = Stroke(7f, cap = StrokeCap.Round))
        }
        Text("${(anim * 100).toInt()}", color = GK.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ResultTile(label: String, value: String?, unit: String, modifier: Modifier, colour: Color) {
    Column(modifier.background(GK.Card, RoundedCornerShape(16.dp)).padding(12.dp)) {
        Text(label, color = GK.Muted, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value ?: "–", color = colour, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(" $unit", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

@Composable
private fun LatencyTile(r: LatencyResult?, label: String, modifier: Modifier) {
    Column(modifier.background(GK.Card, RoundedCornerShape(16.dp)).padding(12.dp)) {
        Text("$label response", color = GK.Muted, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(r?.avg?.toString() ?: "–", color = msColour(r?.avg), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(" ms", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 5.dp))
        }
        if (r != null) {
            Text(RouterCheck.latencyVerdict(r.avg), color = msColour(r.avg), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                "Jitter ${r.jitter ?: "–"} ms · lost ${r.lost}/${r.samples.size + r.lost}",
                color = GK.Muted, fontSize = 11.sp,
            )
            MiniSpark(r.samples)
        }
    }
}

@Composable
private fun MiniSpark(samples: List<Int>) {
    if (samples.size < 2) return
    Canvas(Modifier.fillMaxWidth().height(26.dp).padding(top = 6.dp)) {
        val max = (samples.max().coerceAtLeast(5)).toFloat()
        val step = size.width / (samples.size - 1)
        val path = Path()
        samples.forEachIndexed { i, v ->
            val p = Offset(i * step, size.height - v / max * size.height)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, GK.Gold, style = Stroke(2.5f, cap = StrokeCap.Round))
    }
}

@Composable
private fun LatencyTips(router: LatencyResult?, internet: LatencyResult?, down: Double?, current: WifiSample?) {
    val tips = buildList {
        val r = router?.avg
        val i = internet?.avg
        if (router == null || r == null) add("Your router didn't answer, so its response time couldn't be measured. Some routers ignore these checks; that's normal.")
        else if (r > 30) add("The router is slow to answer (${r} ms; under 10 is normal). That usually means weak Wi-Fi where you're standing, or a busy router. Try again next to it.")
        if ((router?.jitter ?: 0) > 20) add("The Wi-Fi link is jumpy (jitter ${router?.jitter} ms). Interference from neighbours is a common cause; see the channel chart below.")
        if (i != null && r != null && i - r > 60) add("Your Wi-Fi is fine but the line to the internet is laggy. That's your broadband, not your house. Worth a call to your provider if it keeps happening.")
        if ((router?.lost ?: 0) + (internet?.lost ?: 0) > 2) add("Some checks went unanswered, a sign of dropouts. If video calls freeze, this is probably why.")
        if (down != null && current != null && current.linkMbps > 0 && down < current.linkMbps * 0.15 && down < 30)
            add("Your phone's link to the router is ${current.linkMbps} Mbps but the internet speed is far lower, so the slowdown is in the broadband line rather than your Wi-Fi.")
        if (isEmpty()) add("Everything looks healthy. Nothing to fix.")
    }
    Panel(Modifier.padding(top = 10.dp)) {
        Text("What this means", color = GK.Gold, fontWeight = FontWeight.SemiBold)
        tips.forEach {
            Row(Modifier.padding(vertical = 3.dp)) {
                Text("•  ", color = GK.Gold)
                Text(it, color = GK.Text, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SpeedHistoryChart(items: List<SpeedResult>) {
    if (items.size < 2) return
    val anim = remember { Animatable(0f) }
    LaunchedEffect(items.size) { anim.snapTo(0f); anim.animateTo(1f, tween(900)) }
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val max = (items.maxOf { maxOf(it.downMbps, it.upMbps) } * 1.15).coerceAtLeast(10.0)
        val slot = size.width / items.size
        val barW = slot * 0.3f
        items.forEachIndexed { i, h ->
            val x = i * slot + slot * 0.18f
            val dh = (h.downMbps / max * size.height * anim.value).toFloat()
            val uh = (h.upMbps / max * size.height * anim.value).toFloat()
            drawRoundRect(GK.Gold, Offset(x, size.height - dh), Size(barW, dh), androidx.compose.ui.geometry.CornerRadius(4f))
            drawRoundRect(GK.Safe.copy(alpha = 0.7f), Offset(x + barW + 3f, size.height - uh), Size(barW, uh), androidx.compose.ui.geometry.CornerRadius(4f))
        }
    }
    Row {
        Box(Modifier.size(9.dp).background(GK.Gold, RoundedCornerShape(2.dp)).align(Alignment.CenterVertically))
        Text(" Download   ", color = GK.Muted, fontSize = 11.sp)
        Box(Modifier.size(9.dp).background(GK.Safe.copy(alpha = 0.7f), RoundedCornerShape(2.dp)).align(Alignment.CenterVertically))
        Text(" Upload  (oldest → newest)", color = GK.Muted, fontSize = 11.sp)
    }
}

// ---------------------------------------------------------------- Channels

private val humpColours = listOf(
    Color(0xFF5DA9FF), Color(0xFFB07CFF), Color(0xFFFF7CB0), Color(0xFF4ED6D6),
    Color(0xFFFF9E5D), Color(0xFF9BE15D), Color(0xFFFF6B6B), Color(0xFF7C9CFF),
)

@Composable
private fun ChannelSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var neighbours by remember { mutableStateOf<List<Neighbour>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var band by remember { mutableIntStateOf(0) }
    var hasLocation by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }

    fun scan() {
        if (scanning) return
        scanning = true
        scope.launch {
            neighbours = RouterCheck.scanNeighbours(context)
            scanning = false
            val mine = neighbours.firstOrNull { it.isMine }
            if (mine != null) band = if (WifiSampler.band(mine.frequency) == "2.4 GHz") 0 else 1
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasLocation = it
        if (it) scan()
    }

    SectionLabel("Neighbours' Wi-Fi channels")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadarSweep(active = scanning, color = if (scanning) GK.Gold else GK.Muted, size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (neighbours.isEmpty()) "See who's crowding your channel" else "${neighbours.size} networks nearby",
                    color = GK.Text, fontWeight = FontWeight.SemiBold,
                )
                Text("Terraces share walls, so neighbours' Wi-Fi often clashes with yours.", color = GK.Muted, fontSize = 12.sp)
            }
            Button(
                onClick = { if (hasLocation) scan() else launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION) },
                enabled = !scanning,
                colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
            ) { Text(if (neighbours.isEmpty()) "Scan" else "Rescan") }
        }
        if (!hasLocation) {
            Text("Android needs Location permission to list nearby Wi-Fi. Gatekeeper doesn't store or send your location.", color = GK.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }

    if (neighbours.isEmpty()) return
    val bandName = if (band == 0) "2.4 GHz" else "5 GHz"
    SegmentedTabs(listOf("2.4 GHz", "5 GHz"), band) { band = it }
    val inBand = neighbours.filter { WifiSampler.band(it.frequency) == bandName }
    Panel {
        ChannelChart(inBand, bandName)
    }
    val advice = RouterCheck.advise(neighbours, bandName)
    if (advice != null) {
        Panel(Modifier.padding(top = 8.dp)) {
            val cur = advice.current
            val curScore = cur?.let { c -> advice.crowding[c] ?: advice.crowding.minByOrNull { kotlin.math.abs(it.key - c) }?.value }
            val bestScore = advice.crowding[advice.best] ?: 0f
            when {
                cur == null -> Text("Your network isn't on $bandName right now. The clearest channel here is ${advice.best}.", color = GK.Text)
                cur == advice.best || (curScore != null && curScore - bestScore < 0.3f) ->
                    Text("You're on channel $cur, which is already one of the clearest. Nothing to change.", color = GK.Safe, fontWeight = FontWeight.Medium)
                else -> {
                    Text("You're on channel $cur. Channel ${advice.best} is clearer.", color = GK.Caution, fontWeight = FontWeight.SemiBold)
                    Text(
                        "To switch, open your router's settings (the Router button at the top), find Wireless or Wi-Fi settings, and set the $bandName channel to ${advice.best}. Many routers have an \"Auto\" option that does this for you.",
                        color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("How crowded each channel is", color = GK.Muted, fontSize = 12.sp)
            val shown = if (bandName == "2.4 GHz") advice.crowding.toList() else advice.crowding.toList().sortedBy { it.second }.take(6).sortedBy { it.first }
            val worst = (shown.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(0.5f)
            shown.forEach { (ch, v) ->
                val f by animateFloatAsState((v / worst).coerceIn(0.03f, 1f), tween(700), label = "crowd$ch")
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                    Text("Ch $ch", color = if (ch == cur) GK.Gold else GK.Text, fontSize = 12.sp, modifier = Modifier.width(52.dp))
                    Box(Modifier.weight(1f).height(10.dp).background(GK.Night, RoundedCornerShape(5.dp))) {
                        Box(
                            Modifier.fillMaxWidth(f).fillMaxHeight().background(
                                if (ch == advice.best) GK.Safe else if (f > 0.66f) GK.Danger else GK.Caution,
                                RoundedCornerShape(5.dp),
                            )
                        )
                    }
                    Text(
                        when { ch == advice.best -> "  clearest"; ch == cur -> "  you"; else -> "" },
                        color = if (ch == advice.best) GK.Safe else GK.Gold, fontSize = 11.sp, modifier = Modifier.width(60.dp),
                    )
                }
            }
        }
    }

    SectionLabel("Networks you can hear")
    inBand.take(15).forEachIndexed { i, n ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 3.dp)
                .background(if (n.isMine) GK.GoldDeep else GK.Card, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(if (n.isMine) GK.Gold else humpColours[i % humpColours.size], CircleShape))
            Spacer(Modifier.width(10.dp))
            Text(n.ssid + if (n.isMine) "  (yours)" else "", color = GK.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Ch ${n.channel} · ${n.rssi} dBm", color = WifiSampler.colour(n.rssi), fontSize = 12.sp)
        }
    }
}

@Composable
private fun ChannelChart(nets: List<Neighbour>, band: String) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(nets, band) { grow.snapTo(0f); grow.animateTo(1f, tween(1000, easing = FastOutSlowInEasing)) }
    val chMin = if (band == "2.4 GHz") -1 else 32
    val chMax = if (band == "2.4 GHz") 15 else 148
    val axisTicks = if (band == "2.4 GHz") (1..13).toList() else listOf(36, 52, 64, 100, 116, 132, 144)

    Canvas(Modifier.fillMaxWidth().height(220.dp)) {
        val bottomPad = 22f * density
        val h = size.height - bottomPad
        fun x(ch: Float) = (ch - chMin) / (chMax - chMin) * size.width
        fun y(rssi: Int) = h - ((rssi + 100f) / 70f).coerceIn(0f, 1f) * h

        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = GK.Muted.toArgb(); textSize = 10f * density; textAlign = android.graphics.Paint.Align.CENTER
        }
        listOf(-40, -60, -80).forEach { v -> drawLine(GK.Line, Offset(0f, y(v)), Offset(size.width, y(v)), 1f) }
        drawLine(GK.Line, Offset(0f, h), Offset(size.width, h), 2f)
        axisTicks.forEach { t ->
            drawIntoCanvas { it.nativeCanvas.drawText("$t", x(t.toFloat()), size.height - 4f * density, paint) }
        }

        // Each network is a hump centred on its channel; wider channels make wider humps.
        val namePaint = android.graphics.Paint(paint).apply { textSize = 10f * density; isFakeBoldText = true }
        val labelled = nets.sortedByDescending { it.rssi }.take(6).toSet()
        nets.sortedBy { it.isMine }.forEachIndexed { i, n ->
            val halfCh = if (band == "2.4 GHz") 2.2f else n.widthMhz / 10f
            val left = x(n.channel - halfCh)
            val right = x(n.channel + halfCh)
            val peakY = h - (h - y(n.rssi)) * grow.value
            val colour = if (n.isMine) GK.Gold else humpColours[i % humpColours.size]
            val path = Path().apply {
                moveTo(left, h)
                cubicTo(left + (right - left) * 0.15f, peakY, right - (right - left) * 0.15f, peakY, right, h)
            }
            drawPath(path, colour.copy(alpha = if (n.isMine) 0.35f else 0.14f))
            drawPath(path, colour, style = Stroke(if (n.isMine) 4f else 2f))
            if (n in labelled || n.isMine) {
                namePaint.color = colour.toArgb()
                val label = if (n.ssid.length > 14) n.ssid.take(13) + "…" else n.ssid
                val topY = h - (h - y(n.rssi)) * 0.75f * grow.value
                drawIntoCanvas { it.nativeCanvas.drawText(label, ((left + right) / 2f).coerceIn(30f * density, size.width - 30f * density), topY - 4f, namePaint) }
            }
        }
    }
    Text("Channel →   Taller humps are louder networks. Overlapping humps slow each other down.", color = GK.Muted, fontSize = 11.sp)
}
