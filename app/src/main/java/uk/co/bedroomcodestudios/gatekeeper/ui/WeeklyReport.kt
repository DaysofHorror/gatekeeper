package uk.co.bedroomcodestudios.gatekeeper.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.bedroomcodestudios.gatekeeper.data.AppSummary
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class WeekReport(
    val range: String,
    val trackers: Int,
    val scams: Int,
    val calls: Int,
    val companies: Int,
    val topCompanies: List<Pair<String, Int>>,
    val nosiestApps: List<AppSummary>,
    val daily: List<Pair<String, Int>>,
)

fun buildWeekReport(): WeekReport {
    val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
    val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    val today = LocalDate.now()
    val companies = Stats.companyTotals(7)
    return WeekReport(
        range = "${today.minusDays(6).format(fmt)} – ${today.format(fmt)}",
        trackers = Stats.blockedTotal(7),
        scams = Store.alerts.value.count { it.time >= weekAgo },
        calls = Store.callLog.value.count { it.blocked && it.time >= weekAgo },
        companies = companies.size,
        topCompanies = companies.take(5),
        nosiestApps = Stats.appSummaries(7).filter { it.companies.isNotEmpty() }.take(5),
        daily = Stats.dailyBlocked(7),
    )
}

@Composable
fun WeeklyReportDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val report = remember { buildWeekReport() }
    var status by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(GK.Night)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your week", color = GK.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text(report.range, color = GK.Muted, fontSize = 14.sp)
                }
                TextButton(onClick = onClose) { Text("Close", color = GK.Gold) }
            }
            Spacer(Modifier.height(16.dp))

            Reveal(0) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(GK.Panel, RoundedCornerShape(24.dp))
                        .border(1.dp, GK.Line, RoundedCornerShape(24.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedCounter(report.trackers, GK.Gold, 54.sp)
                    Text("tracking attempts blocked", color = GK.Text, fontSize = 16.sp)
                    Text("from ${report.companies} different companies", color = GK.Muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Reveal(1) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReportTile("Scam warnings", report.scams, Modifier.weight(1f))
                    ReportTile("Calls blocked", report.calls, Modifier.weight(1f))
                }
            }

            SectionLabel("Day by day")
            Reveal(2) { Panel { DayBars(report.daily) } }

            if (report.topCompanies.isNotEmpty()) {
                SectionLabel("Who tried hardest to track you")
                Reveal(3) {
                    Panel {
                        val top = report.topCompanies.first().second.coerceAtLeast(1)
                        report.topCompanies.forEachIndexed { i, (c, n) -> BarRow(c, n, top, BubblePalette[i % BubblePalette.size]) }
                    }
                }
            }

            if (report.nosiestApps.isNotEmpty()) {
                SectionLabel("Nosiest apps")
                report.nosiestApps.forEachIndexed { i, a ->
                    Reveal(4 + i) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .background(GK.Card, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GradeBadge(a.grade, 36)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.app, color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1)
                                Text("${a.companies.size} companies · ${a.attempts} attempts", color = GK.Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            status = "Saving…"
                            val uri = withContext(Dispatchers.IO) { ReportImage.save(context, ReportImage.render(report)) }
                            status = if (uri != null) "Saved to Pictures › Gatekeeper" else "Couldn't save the image"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
                ) { Text("Save image") }
                OutlinedButton(onClick = {
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) { ReportImage.save(context, ReportImage.render(report)) }
                        if (uri != null) ReportImage.share(context, uri) else status = "Couldn't create the image"
                    }
                }) { Text("Share", color = GK.Text) }
            }
            status?.let { Text(it, color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun ReportTile(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(GK.Card, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        AnimatedCounter(value, GK.Gold, 28.sp)
        Text(label, color = GK.Muted, fontSize = 13.sp)
    }
}

/** Draws the report as a 1080×1350 image (Instagram portrait size) and saves/shares it. */
object ReportImage {

    fun render(r: WeekReport): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val night = GK.Night.toArgb()
        val panel = GK.Panel.toArgb()
        val gold = GK.Gold.toArgb()
        val text = GK.Text.toArgb()
        val muted = GK.Muted.toArgb()
        c.drawColor(night)

        fun paint(color: Int, size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
            textAlign = align
        }

        // Header
        c.drawText("GATEKEEPER", 80f, 120f, paint(gold, 34f, true).apply { letterSpacing = 0.25f })
        c.drawText("My privacy week", 80f, 200f, paint(text, 64f, true))
        c.drawText(r.range, 80f, 252f, paint(muted, 34f))

        // Hero
        val hero = RectF(60f, 300f, w - 60f, 600f)
        c.drawRoundRect(hero, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = panel })
        c.drawText("%,d".format(r.trackers), w / 2f, 450f, paint(gold, 150f, true, Paint.Align.CENTER))
        c.drawText("tracking attempts blocked", w / 2f, 515f, paint(text, 42f, false, Paint.Align.CENTER))
        c.drawText("from ${r.companies} companies", w / 2f, 565f, paint(muted, 32f, false, Paint.Align.CENTER))

        // Two tiles
        val tileP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = panel }
        c.drawRoundRect(RectF(60f, 630f, w / 2f - 15f, 790f), 40f, 40f, tileP)
        c.drawRoundRect(RectF(w / 2f + 15f, 630f, w - 60f, 790f), 40f, 40f, tileP)
        c.drawText("${r.scams}", 100f, 720f, paint(gold, 72f, true))
        c.drawText("scam warnings", 100f, 765f, paint(muted, 30f))
        c.drawText("${r.calls}", w / 2f + 55f, 720f, paint(gold, 72f, true))
        c.drawText("calls blocked", w / 2f + 55f, 765f, paint(muted, 30f))

        // Top companies
        c.drawText("WHO TRIED HARDEST", 80f, 870f, paint(muted, 28f, true).apply { letterSpacing = 0.15f })
        val top = r.topCompanies.firstOrNull()?.second?.coerceAtLeast(1) ?: 1
        r.topCompanies.take(5).forEachIndexed { i, (name, n) ->
            val y = 930f + i * 62f
            val colour = BubblePalette[i % BubblePalette.size].toArgb()
            c.drawText(name, 80f, y, paint(text, 34f))
            c.drawText("$n", w - 80f, y, paint(colour, 34f, true, Paint.Align.RIGHT))
            val barW = (w - 160f) * (n.toFloat() / top)
            c.drawRoundRect(RectF(80f, y + 14f, 80f + barW, y + 24f), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour })
        }
        if (r.topCompanies.isEmpty()) c.drawText("No trackers recorded this week", 80f, 930f, paint(muted, 34f))

        // Footer
        c.drawText("Protected by Gatekeeper: Scam & Tracker Shield", w / 2f, h - 70f, paint(muted, 28f, false, Paint.Align.CENTER))
        c.drawText("Bedroom Code Studios", w / 2f, h - 30f, paint(gold, 26f, true, Paint.Align.CENTER))
        return bmp
    }

    fun save(context: Context, bmp: Bitmap): Uri? = try {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Gatekeeper-week-${LocalDate.now()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Gatekeeper")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        uri
    } catch (e: Exception) {
        null
    }

    fun share(context: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share your privacy week").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
