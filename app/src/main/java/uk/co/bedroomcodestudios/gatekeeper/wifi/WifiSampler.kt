package uk.co.bedroomcodestudios.gatekeeper.wifi

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.ui.graphics.Color

/** One reading of the Wi-Fi connection. */
data class WifiSample(
    val rssi: Int,          // signal strength in dBm (e.g. -55); closer to 0 = stronger
    val linkMbps: Int,      // speed the phone and router agreed on
    val frequencyMhz: Int,  // 2400s = 2.4 GHz, 5000s = 5 GHz, 6000s = 6 GHz
    val ssid: String?,      // network name (only if location permission is granted)
)

object WifiSampler {

    @Suppress("DEPRECATION")
    fun read(context: Context): WifiSample? {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        if (!wm.isWifiEnabled) return null
        val info = wm.connectionInfo ?: return null
        if (info.networkId == -1 && info.rssi <= -127) return null
        val rssi = info.rssi
        if (rssi <= -127 || rssi >= 0) return null
        val ssid = info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        return WifiSample(rssi, info.linkSpeed, info.frequency, ssid)
    }

    @Suppress("DEPRECATION")
    fun gatewayIp(context: Context): String? {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        val g = wm.dhcpInfo?.gateway ?: return null
        if (g == 0) return null
        return intToIp(g)
    }

    @Suppress("DEPRECATION")
    fun phoneIp(context: Context): String? {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        val ip = wm.connectionInfo?.ipAddress ?: return null
        if (ip == 0) return null
        return intToIp(ip)
    }

    /** Android stores IPv4 addresses little-endian in an int. */
    fun intToIp(i: Int): String = "${i and 0xFF}.${(i shr 8) and 0xFF}.${(i shr 16) and 0xFF}.${(i shr 24) and 0xFF}"

    fun intToBytes(i: Int): ByteArray = byteArrayOf(
        (i and 0xFF).toByte(), ((i shr 8) and 0xFF).toByte(), ((i shr 16) and 0xFF).toByte(), ((i shr 24) and 0xFF).toByte(),
    )

    fun band(freq: Int): String = when {
        freq >= 5925 -> "6 GHz"
        freq >= 4900 -> "5 GHz"
        freq >= 2400 -> "2.4 GHz"
        else -> "?"
    }

    /** 0–100% bar, the way phones usually display it. */
    fun quality(rssi: Int): Int = ((rssi + 100) * 2).coerceIn(0, 100)

    fun label(rssi: Int): String = when {
        rssi >= -55 -> "Excellent"
        rssi >= -67 -> "Good"
        rssi >= -75 -> "Fair"
        rssi >= -82 -> "Weak"
        else -> "Very weak"
    }

    fun colour(rssi: Int?): Color = when {
        rssi == null -> Color(0xFF2A3340)
        rssi >= -55 -> Color(0xFF3DDC97)
        rssi >= -67 -> Color(0xFF9BE15D)
        rssi >= -75 -> Color(0xFFFFB020)
        rssi >= -82 -> Color(0xFFFF8A3D)
        else -> Color(0xFFFF5C5C)
    }

    fun advice(rssi: Int): String = when {
        rssi >= -55 -> "Brilliant here. Fine for 4K streaming, gaming and video calls."
        rssi >= -67 -> "Good. Streaming and video calls should be smooth."
        rssi >= -75 -> "Usable for browsing and HD video, but calls may stutter."
        rssi >= -82 -> "Weak. Expect buffering and dropouts."
        else -> "Very weak. A mesh point or extender would help here."
    }
}
