package uk.co.bedroomcodestudios.gatekeeper.vpn

import uk.co.bedroomcodestudios.gatekeeper.xray.TrackerHit
import uk.co.bedroomcodestudios.gatekeeper.xray.TrackerLog

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer
import uk.co.bedroomcodestudios.gatekeeper.R
import uk.co.bedroomcodestudios.gatekeeper.ui.MainActivity
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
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
        const val ACTION_RESTART = "uk.co.bedroomcodestudios.gatekeeper.RESTART"
        private const val STATUS_CHANNEL = "firewall_status"
        private const val STATUS_ID = 9100

        /** The running firewall, so the car Bluetooth receiver can tell it the car is connected. */
        @Volatile var instance: ShieldVpnService? = null
        /** True while the phone is connected to the car's Bluetooth (set even if the firewall is off). */
        @Volatile var carBluetooth = false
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
    private data class AppId(val label: String, val packages: List<String>)
    private val appIds = ConcurrentHashMap<Int, AppId>()

    /** The user wants the firewall on (it may still be paused for the car). */
    @Volatile private var wanted = false
    @Volatile private var carConnected = false
    private var carConnection: CarConnection? = null
    @Volatile private var projecting = false
    private val carObserver = Observer<Int> { type ->
        projecting = type == CarConnection.CONNECTION_TYPE_PROJECTION || type == CarConnection.CONNECTION_TYPE_NATIVE
        carChanged()
    }

    /**
     * The car counts as connected when Android Auto is running OR the phone is on the car's
     * Bluetooth. Bluetooth connects first, so pausing then gives wireless Android Auto a clear run.
     */
    fun carChanged() {
        val connected = projecting || carBluetooth
        if (connected == carConnected) return
        carConnected = connected
        if (!wanted) return
        if (connected && Store.autoPauseInCar.value) {
            pauseForCar()
        } else if (!connected && Store.vpnPaused.value) {
            Store.vpnPaused.value = false
            startShield()
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        try {
            carConnection = CarConnection(this).also { it.type.observeForever(carObserver) }
        } catch (e: Exception) {
            carConnection = null
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                wanted = false
                Store.vpnPaused.value = false
                stopShield()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                // Bypass list changed: rebuild the VPN so the new list takes effect.
                if (running) {
                    stopShield()
                    startShield()
                }
                return START_STICKY
            }
        }
        wanted = true
        startShield()
        return START_STICKY
    }

    private fun startShield() {
        if (running) return
        if ((projecting || carBluetooth) && Store.autoPauseInCar.value) {
            carConnected = true
            pauseForCar()
            return
        }
        Blocklist.load(this)
        ThreatLists.ensureLoaded(applicationContext)
        val builder = Builder()
            .setSession("Gatekeeper tracker firewall")
            .addAddress(VPN_ADDRESS, 32)
            .addDnsServer(DNS_ADDRESS)
            .addRoute(DNS_ADDRESS, 32)
            .setBlocking(true)
        // Gatekeeper itself, plus every app on the "never filter" list, skips the VPN entirely.
        (Store.bypassApps.value + packageName).forEach { pkg ->
            try {
                builder.addDisallowedApplication(pkg)
            } catch (e: PackageManager.NameNotFoundException) {
                // not installed — ignore
            }
        }
        val established = try { builder.establish() } catch (e: Exception) { null }
        if (established == null) {
            Store.vpnRunning.value = false
            wanted = false
            stopForegroundCompat()
            stopSelf()
            return
        }
        tun = established
        running = true
        Store.vpnRunning.value = true
        Store.vpnPaused.value = false
        showStatus(paused = false)
        pool = Executors.newFixedThreadPool(6)
        reader = Thread({ readLoop(established) }, "gatekeeper-dns").also { it.start() }
    }

    /** Takes the VPN down but keeps the service alive, watching for the car to disconnect. */
    private fun pauseForCar() {
        stopShield()
        Store.vpnPaused.value = true
        showStatus(paused = true)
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
        Stats.flush()
        TrackerLog.flush()
    }

    // ---------- Status notification (keeps the service alive while paused) ----------

    private fun showStatus(paused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(STATUS_CHANNEL, "Firewall status", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shows when the tracker firewall is on or paused for the car"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 9100, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, STATUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(if (paused) "Firewall paused for Android Auto" else "Tracker firewall on")
            .setContentText(if (paused) "It switches back on when you disconnect from the car." else "Blocking trackers in your apps.")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(STATUS_ID, notification)
            }
        } catch (e: Exception) {
            // If Android refuses the foreground service, the firewall still runs; only the pause may not survive.
        }
    }

    private fun stopForegroundCompat() {
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) {}
    }

    override fun onRevoke() {
        wanted = false
        Store.vpnPaused.value = false
        stopShield()
        stopForegroundCompat()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        try { carConnection?.type?.removeObserver(carObserver) } catch (e: Exception) {}
        Store.vpnPaused.value = false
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
        val id = appFor(q)
        val app = id.label
        val pkg = id.packages.firstOrNull()

        // Apps the user has put to sleep get no internet lookups at all.
        val sleeping = Store.sleepingApps.value
        if (id.packages.any { it in sleeping }) {
            write(output, DnsPacket.wrapReply(q, DnsPacket.blockedReply(q)))
            Store.recordDns(q.domain, app, blocked = true, countAsTracker = false, note = "Asleep")
            Stats.record(app, pkg, blocked = true, company = null)
            return
        }

        // Known phishing, scam and malware sites are stopped first, in every app.
        val threat = ThreatLists.match(q.domain)
        if (threat != null) {
            write(output, DnsPacket.wrapReply(q, DnsPacket.blockedReply(q)))
            Store.recordDns(q.domain, app, blocked = true, countAsTracker = false, note = "Dangerous site")
            Stats.record(app, pkg, blocked = true, company = null)
            ThreatLists.onBlocked(applicationContext, q.domain, app, threat)
            return
        }

        val info = TrackerInfo.lookup(q.domain, reportedScam = false)
        if (Blocklist.isBlocked(q.domain)) {
            write(output, DnsPacket.wrapReply(q, DnsPacket.blockedReply(q)))
            Store.recordDns(q.domain, app, blocked = true)
            val company = info?.company ?: TrackerInfo.baseDomain(q.domain)
            Stats.record(app, pkg, blocked = true, company = company)
            logHit(q.domain, company, app, pkg, blocked = true)
            return
        }
        val reply = forward(q.payload, q.domain) ?: return
        write(output, DnsPacket.wrapReply(q, reply))
        Store.recordDns(q.domain, app, blocked = false)
        val trackerCompany = info?.takeIf { it.category.tracker }?.company
        Stats.record(app, pkg, blocked = false, company = trackerCompany)
        if (trackerCompany != null) logHit(q.domain, trackerCompany, app, pkg, blocked = false)
    }

    private fun logHit(domain: String, company: String, app: String, pkg: String?, blocked: Boolean) {
        val screenOn = try { getSystemService(android.os.PowerManager::class.java)?.isInteractive ?: true } catch (e: Exception) { true }
        TrackerLog.record(TrackerHit(System.currentTimeMillis(), TrackerInfo.baseDomain(domain), company, app, pkg ?: "", !screenOn, blocked))
    }

    /** Home-network names (device names, router) must be answered by the router, not the internet. */
    private fun isLocalName(domain: String): Boolean =
        domain.endsWith(".in-addr.arpa") || domain.endsWith(".local") || domain.endsWith(".lan") ||
            domain.endsWith(".home") || domain.endsWith(".localdomain") || domain.endsWith(".home.arpa") || !domain.contains('.')

    @Suppress("DEPRECATION")
    private fun routerDns(): ByteArray? {
        val wm = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java) ?: return null
        val info = wm.dhcpInfo ?: return null
        val ip = if (info.dns1 != 0) info.dns1 else info.gateway
        if (ip == 0) return null
        return uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSampler.intToBytes(ip)
    }

    private fun forward(payload: ByteArray, domain: String): ByteArray? {
        val servers = if (isLocalName(domain)) listOfNotNull(routerDns()) + UPSTREAMS else UPSTREAMS
        for (server in servers) {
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
    private fun appFor(q: DnsQuery): AppId {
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
        if (uid < 0) return AppId("Unknown app", emptyList())
        return appIds.getOrPut(uid) {
            val pkgs = try { packageManager.getPackagesForUid(uid)?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
            AppId(labelFor(uid), if (uid < 10000) emptyList() else pkgs)
        }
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
