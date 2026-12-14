package uk.co.bedroomcodestudios.gatekeeper.wifi

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

enum class DeviceKind(val label: String) {
    ROUTER("Router"), PHONE("Phone / tablet"), TV("TV / streamer"), CAST("Chromecast / Google TV"),
    SPEAKER("Speaker"), PRINTER("Printer"), COMPUTER("Computer"), SMART_HOME("Smart home"),
    CONSOLE("Games console"), UNKNOWN("Device"),
}

data class NetDevice(
    val ip: String,
    val name: String,
    val kind: DeviceKind,
    val isMe: Boolean,
    val details: String,
) {
    val key: String get() = "$name|$ip"
}

/**
 * Finds devices on the home Wi-Fi. Android doesn't let apps read the router's device list,
 * so Gatekeeper (1) knocks on common ports of every address on the network (a refused
 * connection still proves something is there) and (2) listens for devices that announce
 * themselves (Chromecasts, printers, AirPlay speakers…). Phones that stay silent may not appear.
 */
object NetworkScanner {

    private val ports = listOf(80, 443, 8008, 8009, 62078, 9100, 631, 7000, 1400, 554, 445, 22, 5000, 8080, 3074)

    private val mdnsTypes = mapOf(
        "_googlecast._tcp." to DeviceKind.CAST,
        "_androidtvremote2._tcp." to DeviceKind.TV,
        "_airplay._tcp." to DeviceKind.TV,
        "_raop._tcp." to DeviceKind.SPEAKER,
        "_spotify-connect._tcp." to DeviceKind.SPEAKER,
        "_sonos._tcp." to DeviceKind.SPEAKER,
        "_ipp._tcp." to DeviceKind.PRINTER,
        "_printer._tcp." to DeviceKind.PRINTER,
        "_pdl-datastream._tcp." to DeviceKind.PRINTER,
        "_hap._tcp." to DeviceKind.SMART_HOME,
        "_matter._tcp." to DeviceKind.SMART_HOME,
        "_amzn-wplay._tcp." to DeviceKind.TV,
        "_companion-link._tcp." to DeviceKind.PHONE,
        "_smb._tcp." to DeviceKind.COMPUTER,
        "_workstation._tcp." to DeviceKind.COMPUTER,
        "_http._tcp." to DeviceKind.UNKNOWN,
    )

    private class Found(val kind: DeviceKind, var name: String, val ports: MutableSet<Int> = mutableSetOf(), val services: MutableSet<String> = mutableSetOf())

    suspend fun scan(context: Context, progress: (done: Int, total: Int, devices: List<NetDevice>) -> Unit): List<NetDevice> = coroutineScope {
        val app = context.applicationContext
        val gateway = WifiSampler.gatewayIp(app)
        val me = WifiSampler.phoneIp(app)
        val base = (me ?: gateway)?.substringBeforeLast('.') ?: return@coroutineScope emptyList()

        val found = ConcurrentHashMap<String, Found>()
        val mdnsNames = ConcurrentHashMap<String, Pair<String, DeviceKind>>()

        // Listen for self-announcing devices while the address sweep runs.
        val mdnsJob = async(Dispatchers.IO) { discoverMdns(app, mdnsNames) }

        val total = 254
        var done = 0
        val gate = Semaphore(48)
        (1..254).map { n ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val ip = "$base.$n"
                    val open = probe(ip)
                    if (open != null) found[ip] = Found(DeviceKind.UNKNOWN, "", open.toMutableSet())
                    synchronized(this@NetworkScanner) { done++ }
                    if (done % 16 == 0) progress(done, total, build(found, mdnsNames, gateway, me))
                }
            }
        }.awaitAll()

        mdnsJob.await()
        mdnsNames.keys.forEach { ip -> found.putIfAbsent(ip, Found(DeviceKind.UNKNOWN, "")) }
        if (gateway != null) found.putIfAbsent(gateway, Found(DeviceKind.ROUTER, ""))
        if (me != null) found.putIfAbsent(me, Found(DeviceKind.PHONE, ""))

        // Ask the router for names (e.g. "Chris-iPhone", "LivingRoomTV").
        val names = ConcurrentHashMap<String, String>()
        found.keys.map { ip ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(2500) {
                    try {
                        val host = InetAddress.getByName(ip).canonicalHostName
                        if (host != ip) names[ip] = host.substringBefore('.')
                    } catch (e: Exception) {
                    }
                }
            }
        }.awaitAll()
        names.forEach { (ip, n) -> found[ip]?.name = n }

        val result = build(found, mdnsNames, gateway, me)
        progress(total, total, result)
        result
    }

    /** Returns open ports if something answered at this address, or null if nothing is there. */
    private fun probe(ip: String): List<Int>? {
        val open = mutableListOf<Int>()
        var alive = false
        var timeouts = 0
        for (port in ports) {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(ip, port), if (alive) 250 else 350)
                    open += port
                    alive = true
                }
            } catch (e: ConnectException) {
                val msg = e.message.orEmpty()
                if (msg.contains("ECONNREFUSED") || msg.contains("refused", ignoreCase = true)) alive = true
                else if (msg.contains("EHOSTUNREACH") || msg.contains("ENETUNREACH")) return null
            } catch (e: Exception) {
                if (!alive) {
                    timeouts++
                    if (timeouts >= 3) return null
                }
            }
        }
        return if (alive) open else null
    }

    private suspend fun discoverMdns(context: Context, out: ConcurrentHashMap<String, Pair<String, DeviceKind>>) {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        val wifi = context.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("gatekeeper-scan")?.apply { setReferenceCounted(false) }
        try { lock?.acquire() } catch (e: Exception) {}

        val services = mutableListOf<Pair<NsdServiceInfo, DeviceKind>>()
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        mdnsTypes.forEach { (type, kind) ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    synchronized(services) { services += serviceInfo to kind }
                }
            }
            try {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                listeners += listener
            } catch (e: Exception) {
            }
        }
        delay(6000)
        listeners.forEach { try { nsd.stopServiceDiscovery(it) } catch (e: Exception) {} }

        // Resolve one at a time (older Android only allows one at once).
        val snapshot = synchronized(services) { services.toList() }
        for ((info, kind) in snapshot.distinctBy { it.first.serviceName + it.first.serviceType }) {
            val resolved = withTimeoutOrNull(2500) { resolve(nsd, info) } ?: continue
            @Suppress("DEPRECATION")
            val ip = resolved.host?.hostAddress ?: continue
            if (ip.contains(':')) continue
            val friendly = resolved.attributes["fn"]?.let { String(it) }
                ?: resolved.attributes["md"]?.let { String(it) }
                ?: resolved.serviceName
            val existing = out[ip]
            // Prefer the most specific kind (anything beats UNKNOWN).
            if (existing == null || existing.second == DeviceKind.UNKNOWN) out[ip] = friendly to kind
        }
        try { lock?.release() } catch (e: Exception) {}
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        suspendCancellableCoroutine { cont ->
            try {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (cont.isActive) cont.resume(serviceInfo)
                    }
                })
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }

    private fun build(
        found: Map<String, Found>,
        mdns: Map<String, Pair<String, DeviceKind>>,
        gateway: String?,
        me: String?,
    ): List<NetDevice> = found.map { (ip, f) ->
        val announced = mdns[ip]
        val isMe = ip == me
        val kind = when {
            ip == gateway -> DeviceKind.ROUTER
            isMe -> DeviceKind.PHONE
            announced != null && announced.second != DeviceKind.UNKNOWN -> announced.second
            else -> guessKind(f.name, f.ports)
        }
        val name = when {
            isMe -> "This phone"
            ip == gateway -> if (f.name.isNotBlank()) "Your router (${f.name})" else "Your router"
            announced != null -> announced.first
            f.name.isNotBlank() -> f.name
            else -> kind.label
        }
        val details = buildList {
            add(ip)
            describePorts(f.ports).takeIf { it.isNotEmpty() }?.let { add(it) }
        }.joinToString(" · ")
        NetDevice(ip, name, kind, isMe, details)
    }.sortedWith(compareBy<NetDevice>({ it.kind != DeviceKind.ROUTER }, { !it.isMe }, { lastOctet(it.ip) }))

    private fun lastOctet(ip: String) = ip.substringAfterLast('.').toIntOrNull() ?: 0

    private fun guessKind(name: String, ports: Set<Int>): DeviceKind {
        val n = name.lowercase()
        return when {
            listOf("iphone", "ipad", "android", "galaxy", "pixel", "phone", "sm-", "oneplus", "xiaomi", "redmi").any { n.contains(it) } -> DeviceKind.PHONE
            listOf("tv", "roku", "firetv", "fire-tv", "bravia", "shield", "appletv").any { n.contains(it) } -> DeviceKind.TV
            listOf("chromecast", "google-home", "nest").any { n.contains(it) } -> DeviceKind.CAST
            listOf("echo", "alexa", "sonos", "speaker", "homepod").any { n.contains(it) } -> DeviceKind.SPEAKER
            listOf("printer", "hp", "epson", "canon", "brother").any { n.contains(it) } -> DeviceKind.PRINTER
            listOf("xbox", "playstation", "ps4", "ps5", "nintendo", "switch").any { n.contains(it) } -> DeviceKind.CONSOLE
            listOf("desktop", "laptop", "pc", "macbook", "imac", "windows").any { n.contains(it) } -> DeviceKind.COMPUTER
            listOf("ring", "hue", "hive", "tado", "plug", "bulb", "camera", "doorbell").any { n.contains(it) } -> DeviceKind.SMART_HOME
            62078 in ports -> DeviceKind.PHONE
            8008 in ports || 8009 in ports -> DeviceKind.CAST
            9100 in ports || 631 in ports -> DeviceKind.PRINTER
            1400 in ports -> DeviceKind.SPEAKER
            7000 in ports -> DeviceKind.TV
            3074 in ports -> DeviceKind.CONSOLE
            445 in ports || 22 in ports -> DeviceKind.COMPUTER
            554 in ports -> DeviceKind.SMART_HOME
            else -> DeviceKind.UNKNOWN
        }
    }

    private fun describePorts(ports: Set<Int>): String {
        val names = ports.sorted().mapNotNull {
            when (it) {
                80, 8080 -> "web page"
                443 -> "secure web"
                8008, 8009 -> "casting"
                62078 -> "Apple sync"
                9100, 631 -> "printing"
                7000 -> "AirPlay"
                1400 -> "Sonos"
                554 -> "video stream"
                445 -> "file sharing"
                22 -> "remote login"
                3074 -> "Xbox Live"
                else -> null
            }
        }.distinct()
        return if (names.isEmpty()) "" else names.joinToString(", ")
    }
}
