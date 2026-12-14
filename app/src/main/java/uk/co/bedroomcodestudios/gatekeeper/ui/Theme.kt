package uk.co.bedroomcodestudios.gatekeeper.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object GK {
    val Night = Color(0xFF0E1116)
    val Panel = Color(0xFF161B22)
    val Card = Color(0xFF1C232D)
    val Line = Color(0xFF2A3340)
    val Gold = Color(0xFFF2B544)
    val GoldDeep = Color(0xFF3A2B0C)
    val Text = Color(0xFFE6EDF3)
    val Muted = Color(0xFF8B98A8)
    val Safe = Color(0xFF3DDC97)
    val SafeDeep = Color(0xFF0F3325)
    val Caution = Color(0xFFFFB020)
    val CautionDeep = Color(0xFF3A2A08)
    val Danger = Color(0xFFFF5C5C)
    val DangerDeep = Color(0xFF3A1414)
}

private val scheme = darkColorScheme(
    primary = GK.Gold,
    onPrimary = Color(0xFF1A1300),
    secondary = GK.Safe,
    background = GK.Night,
    onBackground = GK.Text,
    surface = GK.Panel,
    onSurface = GK.Text,
    surfaceVariant = GK.Card,
    onSurfaceVariant = GK.Muted,
    outline = GK.Line,
    error = GK.Danger,
)

@Composable
fun GatekeeperTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun ScreenTitle(title: String, subtitle: String) {
    Column(Modifier.padding(top = 20.dp, bottom = 12.dp)) {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = GK.Text)
        Text(subtitle, fontSize = 14.sp, color = GK.Muted)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(GK.Card, RoundedCornerShape(18.dp))
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 12.sp,
        letterSpacing = 1.2.sp,
        fontWeight = FontWeight.SemiBold,
        color = GK.Muted,
        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
    )
}

@Composable
fun Pill(text: String, fg: Color, bg: Color) {
    Box(
        Modifier
            .background(bg, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ToggleRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = GK.Text, fontWeight = FontWeight.Medium)
            Text(detail, color = GK.Muted, fontSize = 13.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GK.Night,
                checkedTrackColor = GK.Gold,
                uncheckedThumbColor = GK.Muted,
                uncheckedTrackColor = GK.Panel,
                uncheckedBorderColor = GK.Line,
            ),
        )
    }
}
