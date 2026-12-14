package uk.co.bedroomcodestudios.gatekeeper.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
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

@Composable
fun CheckScreen(shared: MutableState<String?>) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<Verdict?>(null) }

    fun checkText(text: String) {
        if (text.isBlank()) return
        verdict = ScamAnalyzer.analyse(text)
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

        verdict?.let { VerdictView(it) }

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
private fun VerdictView(v: Verdict) {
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
            progress = { v.score / 100f },
            color = color,
            trackColor = GK.Night,
            modifier = Modifier.fillMaxWidth().height(6.dp),
        )
    }

    if (v.findings.isNotEmpty()) {
        SectionLabel("Why")
        v.findings.forEach { f ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.title, color = GK.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Pill("+${f.weight}", color, deep)
                }
                Text(f.detail, color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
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
