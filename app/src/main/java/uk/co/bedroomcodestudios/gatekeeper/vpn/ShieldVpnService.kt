package uk.co.bedroomcodestudios.gatekeeper.vpn

import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The tracker firewall. It runs as a VPN that lives entirely on the phone: only DNS lookups
 * (the "where is tracker.com?" questions apps ask) are routed into it. Lookups for known
 * trackers get a "doesn't exist" answer; everything else is passed to a normal DNS server.
 * No browsing traffic is routed through it or sent anywhere new.
 */
class ShieldVpnService : VpnService() {

    companion object {
        const val ACTION_START = "uk.co.bedroomcodestudios.gatekeeper.START"
        const val ACTION_STOP = "uk.co.bedroomcodestudios.gatekeeper.STOP"
        private const val VPN_ADDRESS = "10.111.222.1"
        private const val DNS_ADDRESS = "10.111.222.2"
        private val UPSTREAMS = listOf(
            byteArrayOf(1, 1, 1, 1),          // Cloudflare
            byteArrayOf(9, 9, 9, 9),          // Quad9
        )
    }

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var pool: ExecutorService? = null
    @Volatile private var running = false
    private val appNames = ConcurrentHashMap<Int, String>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopShield()
            stopSelf()
            return START_NOT_STICKY
        }
        startShield()
        return START_STICKY
    }

    private fun startShield() {
        if (running) return
        Blocklist.load(this)
        val builder = Builder()
            .setSession("Gatekeeper tracker firewall")
            .addAddress(VPN_ADDRESS, 32)
            .addDnsServer(DNS_ADDRESS)
            .addRoute(DNS_ADDRESS, 32)
            .setBlocking(true)
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
        }
        val established = try { builder.establish() } catch (e: Exception) { null }
        if (established == null) {
            Store.vpnRunning.value = false
            stopSelf()
            return
        }
        tun = established
        running = true
        Store.vpnRunning.value = true
        pool = Executors.newFixedThreadPool(6)
        reader = Thread({ readLoop(established) }, "gatekeeper-dns").also { it.start() }
    }

    private fun stopShield() {
        running = false
        Store.vpnRunning.value = false
        try { tun?.close() } catch (e: Exception) {}
        tun = null
        reader?.interrupt()
        reader = null
        pool?.shutdownNow()
        pool = null
        Store.flushTrackers()
    }

    override fun onRevoke() {
        stopShield()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopShield()
        super.onDestroy()
    }

    private fun readLoop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(32767)
        while (running) {
            val n = try {
                input.read(buffer)
            } catch (e: Exception) {
                break
            }
            if (n <= 0) continue
            val query = DnsPacket.parse(buffer, n) ?: continue
            val workers = pool ?: break
            try {
                workers.execute { handle(query, output) }
            } catch (e: Exception) {
                break
            }
        }
    }

    private fun handle(q: DnsQuery, output: FileOutputStream) {
        val app = appFor(q)
        if (Blocklist.isBlocked(q.domain)) {
            write(output, DnsPacket.wrapReply(q, DnsPacket.blockedReply(q)))
            Store.recordDns(q.domain, app, blocked = true)
            return
        }
        val reply = forward(q.payload) ?: return
        write(output, DnsPacket.wrapReply(q, reply))
        Store.recordDns(q.domain, app, blocked = false)
    }

    private fun forward(payload: ByteArray): ByteArray? {
        for (server in UPSTREAMS) {
            try {
                DatagramSocket().use { socket ->
                    protect(socket)
                    socket.soTimeout = 4000
                    socket.send(DatagramPacket(payload, payload.size, InetAddress.getByAddress(server), 53))
                    val buf = ByteArray(4096)
                    val response = DatagramPacket(buf, buf.size)
                    socket.receive(response)
                    return buf.copyOf(response.length)
                }
            } catch (e: Exception) {
                // try the next server
            }
        }
        return null
    }

    private fun write(output: FileOutputStream, packet: ByteArray) {
        if (!running) return
        try {
            synchronized(output) { output.write(packet) }
        } catch (e: Exception) {
        }
    }

    /** Works out which app asked, so the dashboard can name and shame it. */
    private fun appFor(q: DnsQuery): String {
        val uid = try {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm.getConnectionOwnerUid(
                OsConstants.IPPROTO_UDP,
                InetSocketAddress(InetAddress.getByAddress(q.srcIp), q.srcPort),
                InetSocketAddress(InetAddress.getByAddress(q.dstIp), q.dstPort),
            )
        } catch (e: Exception) {
            -1
        }
        if (uid < 0) return "Unknown app"
        return appNames.getOrPut(uid) { labelFor(uid) }
    }

    private fun labelFor(uid: Int): String {
        if (uid == 0 || uid == 1000) return "Android system"
        val pm = packageManager
        val pkg = pm.getPackagesForUid(uid)?.firstOrNull() ?: return if (uid < 10000) "Android system" else "App #$uid"
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
    }
}
