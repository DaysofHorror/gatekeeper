package uk.co.bedroomcodestudios.gatekeeper.wifi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.sqrt

/** Round-trip times to one place, in milliseconds. */
data class LatencyResult(val label: String, val samples: List<Int>, val lost: Int) {
    val avg: Int? get() = if (samples.isEmpty()) null else samples.average().toInt()
    val min: Int? get() = samples.minOrNull()
    val max: Int? get() = samples.maxOrNull()
    /** Average change between one reading and the next: how "jumpy" the connection is. */
    val jitter: Int? get() = if (samples.size < 2) null else samples.zipWithNext { a, b -> abs(a - b) }.average().toInt()
}

/** A Wi-Fi network the phone can hear, for the channel chart. */
data class Neighbour(
    val ssid: String,
    val rssi: Int,
    val frequency: Int,
    val channel: Int,
    val widthMhz: Int,
    val isMine: Boolean,
)

data class ChannelAdvice(val band: String, val current: Int?, val best: Int, val crowding: Map<Int, Float>)

/**
 * Router check-up: latency to the router and the internet, a free speed test
 * (Cloudflare's public speed test service, no account or key), and a scan of the
 * Wi-Fi networks around the house so you can see which channel is clearest.
 */
object RouterCheck {

    // ------------------------------------------------------------ Latency

    /**
     * Times a TCP handshake. Android apps can't send real pings, but a handshake (or the
     * router refusing one) takes one round trip, which is the same thing ping measures.
     */
    private fun knock(host: String, port: Int, timeoutMs: Int = 1500): Int? {
        val start = System.nanoTime()
        return try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            ((System.nanoTime() - start) / 1_000_000).toInt()
        } catch (e: ConnectException) {
            val msg = e.message.orEmpty()
            if (msg.contains("refused", ignoreCase = true) || msg.contains("ECONNREFUSED")) {
                ((System.nanoTime() - start) / 1_000_000).toInt()
            } else null
        } catch (e: Exception) {
            null
        }
    }

    suspend fun latency(
        label: String,
        host: String,
        ports: List<Int>,
        count: Int = 12,
        onSample: (List<Int>) -> Unit = {},
    ): LatencyResult = withContext(Dispatchers.IO) {
        // Find a port that answers, then keep using it so every sample is comparable.
        val port = ports.firstOrNull { knock(host, it) != null } ?: return@withContext LatencyResult(label, emptyList(), count)
        val samples = mutableListOf<Int>()
        var lost = 0
        repeat(count) {
            val t = knock(host, port)
            if (t == null) lost++ else samples += t.coerceAtLeast(1)
            onSample(samples.toList())
            delay(150)
        }
        LatencyResult(label, samples, lost)
    }

    // ------------------------------------------------------------ Speed test

    private const val SPEED_HOST = "https://speed.cloudflare.com"

    /**
     * Downloads with 4 connections at once for [seconds] and reports Mbps as it goes.
     * Uses about 15–60 MB on a typical home connection.
     */
    suspend fun download(seconds: Int = 8, onSpeed: (Double) -> Unit): Double = coroutineScope {
        val bytes = AtomicLong(0)
        val start = System.nanoTime()
        val endAt = start + seconds * 1_000_000_000L
        val workers = (1..4).map {
            async(Dispatchers.IO) {
                while (isActive && System.nanoTime() < endAt) {
                    try {
                        val c = URL("$SPEED_HOST/__down?bytes=25000000").openConnection() as HttpURLConnection
                        c.connectTimeout = 5000
                        c.readTimeout = 5000
                        c.useCaches = false
                        c.inputStream.use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (System.nanoTime() < endAt) {
                                val n = input.read(buf)
                                if (n < 0) break
                                bytes.addAndGet(n.toLong())
                            }
                        }
                        c.disconnect()
                    } catch (e: Exception) {
                        delay(300)
                    }
                }
            }
        }
        val ticker = async {
            while (System.nanoTime() < endAt) {
                delay(250)
                onSpeed(mbps(bytes.get(), System.nanoTime() - start))
            }
        }
        workers.awaitAll()
        ticker.await()
        mbps(bytes.get(), System.nanoTime() - start).also(onSpeed)
    }

    suspend fun upload(seconds: Int = 6, onSpeed: (Double) -> Unit): Double = coroutineScope {
        val bytes = AtomicLong(0)
        val start = System.nanoTime()
        val endAt = start + seconds * 1_000_000_000L
        val chunk = ByteArray(64 * 1024) { (it * 31).toByte() }
        val workers = (1..3).map {
            async(Dispatchers.IO) {
                while (isActive && System.nanoTime() < endAt) {
                    try {
                        val c = URL("$SPEED_HOST/__up").openConnection() as HttpURLConnection
                        c.connectTimeout = 5000
                        c.readTimeout = 5000
                        c.doOutput = true
                        c.requestMethod = "POST"
                        c.setRequestProperty("Content-Type", "application/octet-stream")
                        c.setFixedLengthStreamingMode(8 * 1024 * 1024)
                        var sent = 0
                        c.outputStream.use { out ->
                            while (sent < 8 * 1024 * 1024) {
                                if (System.nanoTime() >= endAt) break
                                val n = minOf(chunk.size, 8 * 1024 * 1024 - sent)
                                out.write(chunk, 0, n)
                                sent += n
                                bytes.addAndGet(n.toLong())
                            }
                        }
                        if (sent >= 8 * 1024 * 1024) try { c.inputStream.use { it.readBytes() } } catch (e: Exception) {}
                        c.disconnect()
                    } catch (e: Exception) {
                        delay(300)
                    }
                }
            }
        }
        val ticker = async {
            while (System.nanoTime() < endAt) {
                delay(250)
                onSpeed(mbps(bytes.get(), System.nanoTime() - start))
            }
        }
        workers.awaitAll()
        ticker.await()
        mbps(bytes.get(), System.nanoTime() - start).also(onSpeed)
    }

    private fun mbps(bytes: Long, nanos: Long): Double =
        if (nanos <= 0) 0.0 else bytes * 8.0 / (nanos / 1_000_000_000.0) / 1_000_000.0

    fun speedVerdict(down: Double): String = when {
        down >= 100 -> "Very fast. Several 4K streams and big downloads at once, no problem."
        down >= 40 -> "Fast. Fine for 4K streaming and video calls together."
        down >= 15 -> "OK. HD streaming is fine; 4K may buffer if others are online."
        down >= 5 -> "Slow. Fine for browsing and SD video, but expect buffering."
        else -> "Very slow. Try again next to the router to see if it's the Wi-Fi or the line."
    }

    fun latencyVerdict(ms: Int?): String = when {
        ms == null -> "No answer"
        ms <= 10 -> "Excellent"
        ms <= 30 -> "Good"
        ms <= 60 -> "OK"
        ms <= 100 -> "Laggy"
        else -> "Poor"
    }

    // ------------------------------------------------------------ Neighbours' channels

    fun channelOf(freq: Int): Int = when {
        freq == 2484 -> 14
        freq in 2412..2472 -> (freq - 2407) / 5
        freq in 5000..5900 -> (freq - 5000) / 5
        freq >= 5925 -> (freq - 5950) / 5
        else -> 0
    }

    private fun widthOf(r: ScanResult): Int = when (r.channelWidth) {
        ScanResult.CHANNEL_WIDTH_40MHZ -> 40
        ScanResult.CHANNEL_WIDTH_80MHZ -> 80
        ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
        else -> 20
    }

    /**
     * Asks Android for a fresh Wi-Fi scan and returns everything it heard.
     * Android limits apps to 4 scans every 2 minutes; if a fresh scan is refused,
     * the most recent results are used instead.
     */
    @Suppress("DEPRECATION")
    suspend fun scanNeighbours(context: Context): List<Neighbour> {
        val app = context.applicationContext
        val wm = app.getSystemService(WifiManager::class.java) ?: return emptyList()
        val mineBssid = try { wm.connectionInfo?.bssid } catch (e: Exception) { null }
        val mySsid = WifiSampler.read(app)?.ssid

        withTimeoutOrNull(8000) {
            suspendCancellableCoroutine<Unit> { cont ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) {
                        try { app.unregisterReceiver(this) } catch (e: Exception) {}
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
                val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                else app.registerReceiver(receiver, filter)
                cont.invokeOnCancellation { try { app.unregisterReceiver(receiver) } catch (e: Exception) {} }
                val started = try { wm.startScan() } catch (e: Exception) { false }
                if (!started) {
                    try { app.unregisterReceiver(receiver) } catch (e: Exception) {}
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }

        val results = try { wm.scanResults ?: emptyList() } catch (e: SecurityException) { emptyList() }
        return results.map { r ->
            val name = r.SSID?.takeIf { it.isNotBlank() } ?: "(hidden network)"
            Neighbour(
                ssid = name,
                rssi = r.level,
                frequency = r.frequency,
                channel = channelOf(r.frequency),
                widthMhz = widthOf(r),
                isMine = (mineBssid != null && r.BSSID == mineBssid) || (mySsid != null && name == mySsid),
            )
        }.sortedByDescending { it.rssi }
    }

    /**
     * Scores each channel by how much louder neighbours overlap it. On 2.4 GHz only
     * channels 1, 6 and 11 don't overlap each other, so those are the only ones worth picking.
     */
    fun advise(neighbours: List<Neighbour>, band: String): ChannelAdvice? {
        val inBand = neighbours.filter { WifiSampler.band(it.frequency) == band }
        val mine = inBand.firstOrNull { it.isMine }
        val others = inBand.filter { !it.isMine }
        val candidates = if (band == "2.4 GHz") listOf(1, 6, 11) else listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140)
        if (inBand.isEmpty()) return null
        val crowding = candidates.associateWith { ch ->
            others.sumOf { n ->
                val spreadMhz = if (band == "2.4 GHz") 22 else n.widthMhz
                val gap = abs(ch - n.channel) * 5
                if (gap >= spreadMhz) 0.0
                else {
                    // Louder neighbours count for more: -40 dBm = 1.0, -90 dBm = 0.
                    val loud = ((n.rssi + 90) / 50.0).coerceIn(0.05, 1.0)
                    loud * (1.0 - gap.toDouble() / spreadMhz)
                }
            }.toFloat()
        }
        val best = crowding.minByOrNull { it.value }!!.key
        return ChannelAdvice(band, mine?.channel, best, crowding)
    }

    /** A rough 0–100 score for the whole check-up, for the big dial. */
    fun overallScore(router: LatencyResult?, internet: LatencyResult?, down: Double?, rssi: Int?): Int {
        val parts = mutableListOf<Double>()
        router?.avg?.let { parts += (1.0 - (it - 2) / 40.0).coerceIn(0.0, 1.0) }
        internet?.avg?.let { parts += (1.0 - (it - 8) / 120.0).coerceIn(0.0, 1.0) }
        down?.let { parts += (sqrt(it) / 10.0).coerceIn(0.0, 1.0) }
        rssi?.let { parts += WifiSampler.quality(it) / 100.0 }
        return if (parts.isEmpty()) 0 else (parts.average() * 100).toInt()
    }
}
