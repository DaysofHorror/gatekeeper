package uk.co.bedroomcodestudios.gatekeeper.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.co.bedroomcodestudios.gatekeeper.check.Level
import uk.co.bedroomcodestudios.gatekeeper.check.ScamAnalyzer
import uk.co.bedroomcodestudios.gatekeeper.check.Verdict
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.net.Community
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CheckScreen(shared: MutableState<String?>) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<Verdict?>(null) }
    var checkedText by remember { mutableStateOf("") }
    val alerts by Store.alerts.collectAsState()
    val timeFormat = remember { SimpleDateFormat("d MMM, HH:mm", Locale.UK) }

    fun checkText(text: String) {
        if (text.isBlank()) return
        verdict = ScamAnalyzer.analyse(text)
        checkedText = text
        Store.countCheck()
    }

    LaunchedEffect(shared.value) {
        val incoming = shared.value
        if (incoming != null) {
            input = incoming
            checkText(incoming)
            shared.value = null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        ScreenTitle("Scam checker", "Paste or share a text, email or link")

        OutlinedTextField(
            value = input,
            onValueChange = { input = it; verdict = null },
            placeholder = { Text("e.g. Royal Mail: your parcel is on hold, pay £1.45 at royalmail-redelivery.top") },
            minLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { checkText(input) },
                enabled = input.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
            ) { Text("Check it") }
            OutlinedButton(onClick = {
                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                if (!text.isNullOrBlank()) {
                    input = text
                    checkText(text)
                }
            }) { Text("Paste & check", color = GK.Text) }
            if (input.isNotEmpty()) {
                TextButton(onClick = { input = ""; verdict = null }) { Text("Clear", color = GK.Muted) }
            }
        }

        verdict?.let { v -> key(v) { VerdictView(v, checkedText) } }

        if (alerts.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionLabel("Recent warnings") }
                TextButton(onClick = { Store.clearAlerts() }) { Text("Clear", color = GK.Gold) }
            }
            alerts.take(15).forEachIndexed { i, a ->
                Reveal(i) {
                    val danger = a.level == "DANGER"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(GK.Card, RoundedCornerShape(14.dp))
                            .clickable {
                                input = a.text
                                checkText(a.text)
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (a.title.isNotBlank()) a.title else a.source,
                                color = GK.Text, fontWeight = FontWeight.Medium, maxLines = 1,
                            )
                            Text("${a.source} · ${timeFormat.format(Date(a.time))} · ${a.reason}", color = GK.Muted, fontSize = 12.sp, maxLines = 2)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (danger) Pill("Scam", GK.Danger, GK.DangerDeep) else Pill("Suspicious", GK.Caution, GK.CautionDeep)
                    }
                }
            }
        }

        SectionLabel("Golden rules")
        Panel {
            listOf(
                "Never share a code you've been texted, even with someone claiming to be your bank.",
                "Banks will never ask you to move money to a \"safe account\".",
                "Not sure? Contact the company using their app or the number on your card.",
                "Forward scam texts to 7726 (free) to report them to your network.",
            ).forEach {
                Row(Modifier.padding(vertical = 4.dp)) {
                    Text("•  ", color = GK.Gold)
                    Text(it, color = GK.Text, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun VerdictView(v: Verdict, checkedText: String) {
    var meterTarget by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) { meterTarget = v.score / 100f }
    val meter by animateFloatAsState(meterTarget, tween(1100, easing = FastOutSlowInEasing), label = "meter")
    var reportState by remember { mutableStateOf<String?>(null) }
    val reportNumbers = remember(checkedText) { ScamAnalyzer.numbersIn(checkedText) }
    val reportDomains = remember(checkedText) { ScamAnalyzer.domainsIn(checkedText) }

    val (title, sub, color, deep) = when (v.level) {
        Level.DANGER -> Quad("Likely a scam", "Don't tap any links or reply.", GK.Danger, GK.DangerDeep)
        Level.SUSPICIOUS -> Quad("Suspicious", "Some warning signs. Treat with care.", GK.Caution, GK.CautionDeep)
        Level.LOW -> Quad(
            "No obvious warning signs",
            if (v.findings.isEmpty()) "Nothing matched known scam patterns, but stay alert." else "Only minor signs found.",
            GK.Safe, GK.SafeDeep,
        )
    }
    val icon = when (v.level) {
        Level.DANGER -> Icons.Outlined.Error
        Level.SUSPICIOUS -> Icons.Outlined.Warning
        Level.LOW -> Icons.Outlined.CheckCircle
    }

    Spacer(Modifier.height(16.dp))
    Reveal(0) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(deep, RoundedCornerShape(20.dp))
            .border(1.dp, color, RoundedCornerShape(20.dp))
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(GK.Night, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(30.dp))
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(title, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(sub, color = GK.Text, fontSize = 13.sp)
            }
            Text("${v.score}", color = color, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { meter },
            color = color,
            trackColor = GK.Night,
            modifier = Modifier.fillMaxWidth().height(6.dp),
        )
    }
    }

    if (v.findings.isNotEmpty()) {
        SectionLabel("Why")
        v.findings.forEachIndexed { i, f ->
            Reveal(i + 1) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.title, color = GK.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Pill("+${f.weight}", color, deep)
                }
                Text(f.detail, color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
            }
        }
    }

    if (v.level != Level.LOW && (reportNumbers.isNotEmpty() || reportDomains.isNotEmpty())) {
        Spacer(Modifier.height(8.dp))
        Panel {
            Text("Help protect others", color = GK.Text, fontWeight = FontWeight.SemiBold)
            Text(
                "Report the " + listOfNotNull(
                    if (reportNumbers.isNotEmpty()) "number" + (if (reportNumbers.size > 1) "s" else "") else null,
                    if (reportDomains.isNotEmpty()) "website" + (if (reportDomains.size > 1) "s" else "") else null,
                ).joinToString(" and ") + " in this message. Only those are sent, never the message itself.",
                color = GK.Muted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(10.dp))
            val state = reportState
            if (state == null) {
                Button(
                    onClick = {
                        reportState = "Sending…"
                        val total = reportNumbers.size + reportDomains.size
                        var finished = 0
                        var anyOk = false
                        val onDone: (Boolean) -> Unit = { ok ->
                            finished++
                            if (ok) anyOk = true
                            if (finished == total) {
                                reportState = if (anyOk) "Reported. Thank you!" else "Saved on this phone. Couldn't reach the server, so others won't see it yet."
                            }
                        }
                        reportNumbers.forEach { Community.report("number", it, v.findings.firstOrNull()?.title ?: "", onDone) }
                        reportDomains.forEach { Community.report("link", it, v.findings.firstOrNull()?.title ?: "", onDone) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GK.Danger, contentColor = GK.Night),
                ) { Text("Report as scam") }
            } else {
                Text(state, color = GK.Gold, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (v.links.isNotEmpty()) {
        SectionLabel("Links found")
        v.links.forEach { l ->
            Panel {
                Text(l.host, color = if (l.flags.isEmpty()) GK.Text else GK.Caution, fontWeight = FontWeight.SemiBold)
                Text(l.url, color = GK.Muted, fontSize = 12.sp, maxLines = 2)
                if (l.flags.isEmpty()) Text("No problems spotted with this address", color = GK.Safe, fontSize = 12.sp)
            }
        }
    }
}

private data class Quad(val a: String, val b: String, val c: Color, val d: Color)
