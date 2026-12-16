package uk.co.bedroomcodestudios.gatekeeper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.co.bedroomcodestudios.gatekeeper.vpn.ThreatLists
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ukShort = SimpleDateFormat("d/M/yy HH:mm", Locale.UK)

/** Scam & malware protection: the lists, their status, and recently stopped sites. */
@Composable
fun ThreatPanel(firewallOn: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { ThreatLists.ensureLoaded(context) }
    val on by ThreatLists.enabled.collectAsState()
    val total by ThreatLists.total.collectAsState()
    val states by ThreatLists.state.collectAsState()
    val updating by ThreatLists.updating.collectAsState()
    val recent by ThreatLists.recent.collectAsState()
    val blocked by ThreatLists.blockedCount.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val active = on && firewallOn && total > 0
    val nf = NumberFormat.getIntegerInstance(Locale.UK)

    val pulse = rememberInfiniteTransition(label = "threat")
    val ring by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearOutSlowInEasing)), label = "ring")

    Panel(Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                val col = if (active) GK.Safe else GK.Muted
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2, size.height / 2)
                    if (active) drawCircle(col.copy(alpha = (1f - ring) * 0.5f), size.minDimension / 2 * (0.55f + ring * 0.45f), c, style = Stroke(3f))
                    drawCircle(col.copy(alpha = 0.15f), size.minDimension * 0.32f, c)
                }
                Icon(if (active) Icons.Outlined.GppGood else Icons.Outlined.GppBad, null, tint = col, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Scam & malware protection", color = GK.Text, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        updating && total == 0 -> "Downloading lists of dangerous sites…"
                        !on -> "Off"
                        !firewallOn -> "Turn the firewall on to use it"
                        total == 0 -> "No lists downloaded yet"
                        else -> "Guarding against ${nf.format(total)} dangerous sites · ${nf.format(blocked)} stopped"
                    },
                    color = GK.Muted, fontSize = 13.sp,
                )
            }
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = GK.Muted)
        }

        if (recent.isNotEmpty()) {
            val last = recent.first()
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp).background(GK.DangerDeep, RoundedCornerShape(12.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(GK.Danger, CircleShape))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("Last stopped: ${last.domain}", color = GK.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${last.app} · ${last.source} · ${ukShort.format(Date(last.time))}", color = GK.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        AnimatedVisibility(expanded) {
            Column {
                ToggleRow(
                    "Block dangerous websites",
                    "Stops phishing, scam and malware sites in every app, even if you tap the link. Lists update twice a day, for free.",
                    on,
                ) { ThreatLists.setEnabled(it) }

                Text("LISTS", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                ThreatLists.sources.forEach { s ->
                    val st = states[s.id]
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp).background(GK.Card, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, color = GK.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(s.detail, color = GK.Muted, fontSize = 11.sp)
                            Text(
                                when {
                                    st == null -> ""
                                    st.error != null && st.count == 0 -> "Couldn't download: ${st.error}"
                                    st.updated == 0L -> "Not downloaded yet"
                                    else -> "${nf.format(st.count)} sites · updated ${ukShort.format(Date(st.updated))}" + (st.error?.let { " (last update failed)" } ?: "")
                                },
                                color = if (st?.error != null) GK.Caution else GK.Gold, fontSize = 11.sp,
                            )
                            Text(s.credit, color = GK.Muted.copy(alpha = 0.7f), fontSize = 10.sp)
                        }
                        Switch(
                            checked = st?.enabled ?: true,
                            onCheckedChange = { v -> scope.launch { ThreatLists.setSourceEnabled(context, s.id, v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = GK.Night, checkedTrackColor = GK.Gold),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { scope.launch { ThreatLists.update(context, force = true) } }, enabled = !updating) {
                        Text(if (updating) "Updating…" else "Update now", color = GK.Gold)
                    }
                    if (updating) CircularProgressIndicator(color = GK.Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                }

                if (recent.isNotEmpty()) {
                    Text("RECENTLY STOPPED", color = GK.Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    recent.take(10).forEach { h ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(h.domain, color = GK.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${h.app} · ${h.source}", color = GK.Muted, fontSize = 11.sp)
                            }
                            Text(ukShort.format(Date(h.time)), color = GK.Muted, fontSize = 11.sp)
                        }
                    }
                    TextButton(onClick = { ThreatLists.clearRecent() }) { Text("Clear list", color = GK.Muted) }
                }
                Text(
                    "If a site you trust is blocked by mistake, tap it in the Live list and choose Always allow.",
                    color = GK.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
