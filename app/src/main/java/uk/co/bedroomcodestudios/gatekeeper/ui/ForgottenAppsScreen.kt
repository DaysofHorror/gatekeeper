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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyCheck
import uk.co.bedroomcodestudios.gatekeeper.tidy.AppAge
import uk.co.bedroomcodestudios.gatekeeper.tidy.ForgottenApps

/** Privacy-tab card that opens the tidy-up screen. */
@Composable
fun ForgottenAppsCard(onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(GK.Panel, RoundedCornerShape(20.dp))
            .border(1.dp, GK.Line, RoundedCornerShape(20.dp))
            .clickable { onOpen() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).background(GK.GoldDeep, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.CleaningServices, null, tint = GK.Gold, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Forgotten apps", color = GK.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("Apps you don't use any more, and old apps that no longer get security fixes.", color = GK.Muted, fontSize = 12.sp)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = GK.Gold)
    }
}

@Composable
fun ForgottenAppsScreen(resumeTick: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val apps by ForgottenApps.apps.collectAsState()
    val kept by ForgottenApps.kept.collectAsState()
    var loading by remember { mutableStateOf(true) }
    var filter by remember { mutableIntStateOf(0) }
    var showKept by remember { mutableStateOf(false) }
    val hasUsage = remember(resumeTick) { Guards.usageAccessOn(context) }

    // Rescan when coming back (e.g. after uninstalling something).
    LaunchedEffect(resumeTick) {
        loading = apps.isEmpty()
        ForgottenApps.scan(context)
        loading = false
    }

    val unused = apps.filter { it.unused && it.pkg !in kept }.sortedByDescending { it.bytes ?: 0L }
    val outdated = apps.filter { it.outdated && it.pkg !in kept }.sortedBy { it.targetSdk }
    val shown = when (filter) { 0 -> unused; 1 -> outdated; else -> apps.filter { it.pkg !in kept }.sortedBy { it.lastUsed ?: 0L } }
    val reclaim = unused.sumOf { it.bytes ?: 0L }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = GK.Night) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = GK.Text) }
                    Text("Forgotten apps", color = GK.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }

                TidyGauge(unused.size, outdated.size, apps.size, reclaim, loading)

                if (!hasUsage) {
                    Panel(Modifier.padding(bottom = 8.dp)) {
                        Text("Allow usage access to see when you last opened each app", color = GK.Caution, fontWeight = FontWeight.SemiBold)
                        Text("Without it, Gatekeeper can still find old apps but can't tell which ones you've stopped using, or how much space they take.", color = GK.Muted, fontSize = 12.sp)
                        TextButton(onClick = { SpyCheck.open(context, Guards.usageAccessIntent()) }) { Text("Allow usage access", color = GK.Gold) }
                    }
                }

                SegmentedTabs(listOf("Unused (${unused.size})", "Outdated (${outdated.size})", "All"), filter) { filter = it }
                Text(
                    when (filter) {
                        0 -> "Not opened for 3 months or more. Old apps can still run in the background, use data and share your details, so it's worth removing ones you don't need."
                        1 -> "Built for Android 10 or older, or not updated for 2 years. These miss newer Android protections, and if the developer has given up they won't get security fixes."
                        else -> "Every app you installed, least recently used first."
                    },
                    color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp),
                )

                if (!loading && shown.isEmpty()) {
                    Panel { Text(if (filter == 1) "Nothing out of date. Nice." else "Nothing to tidy. Nice.", color = GK.Safe) }
                }
                shown.forEachIndexed { i, a ->
                    Reveal(if (i < 10) i else 0) { AppAgeRow(a, filter) }
                }

                if (kept.isNotEmpty()) {
                    TextButton(onClick = { showKept = !showKept }) {
                        Text(if (showKept) "Hide apps you're keeping" else "Apps you're keeping (${kept.size})", color = GK.Muted)
                    }
                    if (showKept) apps.filter { it.pkg in kept }.forEach { a -> AppAgeRow(a, filter, keptRow = true) }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun AppAgeRow(a: AppAge, filter: Int, keptRow: Boolean = false) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).background(GK.Card, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.label, color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (a.bytes != null) Text(ForgottenApps.size(a.bytes), color = GK.Gold, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
        }
        val opened = when {
            a.lastUsed != null -> "Opened ${ForgottenApps.ago(a.unusedDays ?: 0)}"
            a.installedDays >= 90 -> "Not opened in the last year"
            else -> "Installed ${ForgottenApps.ago(a.installedDays)}"
        }
        Text(
            "$opened · Updated ${ForgottenApps.ago(a.updatedDays)}",
            color = if (a.unused) GK.Caution else GK.Muted, fontSize = 12.sp,
        )
        Text(
            "Built for ${ForgottenApps.androidName(a.targetSdk)}" + if (!a.fromStore) " · Not from an app store" else "",
            color = if (a.targetSdk < 30) GK.Danger else GK.Muted, fontSize = 12.sp,
        )
        Row {
            TextButton(onClick = { SpyCheck.open(context, SpyCheck.uninstall(a.pkg), SpyCheck.appDetails(a.pkg)) }) { Text("Uninstall", color = GK.Danger) }
            TextButton(onClick = { SpyCheck.open(context, SpyCheck.appDetails(a.pkg)) }) { Text("App info", color = GK.Gold) }
            TextButton(onClick = { ForgottenApps.setKept(a.pkg, !keptRow) }) { Text(if (keptRow) "Show again" else "Keep it", color = GK.Muted) }
        }
    }
}

@Composable
private fun TidyGauge(unused: Int, outdated: Int, total: Int, reclaim: Long, loading: Boolean) {
    val frac by animateFloatAsState(if (total == 0) 0f else unused.toFloat() / total, tween(1000, easing = FastOutSlowInEasing), label = "tidy")
    val frac2 by animateFloatAsState(if (total == 0) 0f else outdated.toFloat() / total, tween(1200, easing = FastOutSlowInEasing), label = "tidy2")
    val spin = rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "a")
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r1 = size.minDimension / 2 - 8f
                val r2 = r1 - 22f
                fun ring(r: Float, f: Float, col: androidx.compose.ui.graphics.Color, start: Float) {
                    val tl = Offset(size.width / 2 - r, size.height / 2 - r)
                    drawArc(GK.Line, 0f, 360f, false, tl, Size(r * 2, r * 2), style = Stroke(14f))
                    drawArc(col, start, 360f * f, false, tl, Size(r * 2, r * 2), style = Stroke(14f, cap = StrokeCap.Round))
                }
                if (loading) ring(r1, 0.25f, GK.Gold, angle) else {
                    ring(r1, frac, GK.Caution, -90f)
                    ring(r2, frac2, GK.Danger, -90f)
                }
            }
            Text(if (loading) "…" else "$total", color = GK.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(if (loading) "Checking your apps…" else "$total apps installed", color = GK.Text, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(GK.Caution, CircleShape))
                Text("  $unused unused", color = GK.Muted, fontSize = 13.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(GK.Danger, CircleShape))
                Text("  $outdated outdated", color = GK.Muted, fontSize = 13.sp)
            }
            if (reclaim > 0) Text("Removing unused apps frees about ${ForgottenApps.size(reclaim)}", color = GK.Gold, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
