package uk.co.bedroomcodestudios.gatekeeper.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.net.Community
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CallsScreen(resumeTick: Int) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val guardOn = remember(resumeTick, refresh) { Guards.callGuardOn(context) }
    val settings by Store.callSettings.collectAsState()
    val blockList by Store.blockList.collectAsState()
    val log by Store.callLog.collectAsState()
    val community by Store.communityNumbers.collectAsState()
    var reported by remember { mutableStateOf(setOf<String>()) }

    var newNumber by remember { mutableStateOf("") }
    var newLabel by remember { mutableStateOf("") }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Store.updateCallSettings { it.copy(blockNonContacts = true) }
    }
    val timeFormat = remember { SimpleDateFormat("d MMM, HH:mm", Locale.UK) }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        item { ScreenTitle("Call guard", "Stops scam and nuisance calls before they ring") }

        if (!guardOn) {
            item {
                Panel {
                    Text("Call guard is off", color = GK.Danger, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Android needs you to choose Gatekeeper as your caller ID & spam app. Your normal phone app keeps working as usual.",
                        color = GK.Muted, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { Guards.callGuardIntent(context)?.let { roleLauncher.launch(it) } },
                        colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
                    ) { Text("Turn on call guard") }
                }
            }
        }

        item {
            SectionLabel("Rules")
            Panel {
                ToggleRow("Block withheld numbers", "Callers who hide their number", settings.blockWithheld) { on ->
                    Store.updateCallSettings { it.copy(blockWithheld = on) }
                }
                ToggleRow("Block scam-prone UK ranges", "070 personal numbers, 0871-0873 and 09 premium rate", settings.blockSuspiciousRanges) { on ->
                    Store.updateCallSettings { it.copy(blockSuspiciousRanges = on) }
                }
                ToggleRow(
                    "Block numbers reported by others",
                    "${community.size} scam numbers reported by Gatekeeper users",
                    settings.blockCommunityNumbers,
                ) { on ->
                    Store.updateCallSettings { it.copy(blockCommunityNumbers = on) }
                }
                ToggleRow("Block international calls", "Any number not starting +44 / 0", settings.blockInternational) { on ->
                    Store.updateCallSettings { it.copy(blockInternational = on) }
                }
                ToggleRow("Only allow my contacts", "Strictest mode: everyone else is blocked", settings.blockNonContacts) { on ->
                    if (on && context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                        contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                    } else {
                        Store.updateCallSettings { it.copy(blockNonContacts = on) }
                    }
                }
            }
        }

        item {
            SectionLabel("Block list")
            Panel {
                OutlinedTextField(
                    value = newNumber,
                    onValueChange = { newNumber = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newLabel,
                    onValueChange = { newLabel = it },
                    label = { Text("Name or note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        Store.addBlocked(newNumber, newLabel)
                        newNumber = ""
                        newLabel = ""
                    },
                    enabled = newNumber.any { it.isDigit() },
                    colors = ButtonDefaults.buttonColors(containerColor = GK.Gold, contentColor = GK.Night),
                ) { Text("Block this number") }
            }
        }

        if (blockList.isEmpty()) {
            item { Text("No numbers blocked yet.", color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
        }
        items(blockList) { b ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .background(GK.Card, RoundedCornerShape(14.dp))
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(b.number, color = GK.Text, fontWeight = FontWeight.Medium)
                    if (b.label.isNotBlank()) Text(b.label, color = GK.Muted, fontSize = 13.sp)
                }
                IconButton(onClick = { Store.removeBlocked(b) }) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Unblock", tint = GK.Muted)
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionLabel("Recent calls screened") }
                if (log.isNotEmpty()) {
                    TextButton(onClick = { Store.clearCallLog() }) { Text("Clear", color = GK.Gold) }
                }
            }
        }
        if (log.isEmpty()) {
            item {
                Text(
                    "Calls from numbers outside your contacts will appear here once the call guard is on.",
                    color = GK.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
                )
            }
        }
        itemsIndexed(log) { i, e ->
            Reveal(if (i < 8) i else 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .background(GK.Card, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.number, color = GK.Text, fontWeight = FontWeight.Medium)
                    Text("${timeFormat.format(Date(e.time))} · ${e.reason}", color = GK.Muted, fontSize = 12.sp)
                }
                if (e.blocked) Pill("Blocked", GK.Danger, GK.DangerDeep) else Pill("Allowed", GK.Safe, GK.SafeDeep)
                if (!e.blocked && e.number != "Withheld") {
                    TextButton(onClick = { Store.addBlocked(e.number, "") }) { Text("Block", color = GK.Gold, fontSize = 12.sp) }
                }
                if (e.number != "Withheld") {
                    val done = e.number in reported || Community.cleanNumber(e.number) in community
                    TextButton(
                        enabled = !done,
                        onClick = {
                            reported = reported + e.number
                            Community.report("number", e.number, "Reported from call log")
                        },
                    ) { Text(if (done) "Reported" else "Report", color = if (done) GK.Muted else GK.Danger, fontSize = 12.sp) }
                }
            }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
