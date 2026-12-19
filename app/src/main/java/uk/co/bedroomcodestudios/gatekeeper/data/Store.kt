package uk.co.bedroomcodestudios.gatekeeper.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class CallSettings(
    val blockWithheld: Boolean = true,
    val blockSuspiciousRanges: Boolean = true,
    val blockInternational: Boolean = false,
    val blockNonContacts: Boolean = false,
    val blockCommunityNumbers: Boolean = true,
)

data class WatchSettings(
    val watchTexts: Boolean = true,
    val watchEmails: Boolean = true,
    val logSensors: Boolean = true,
)

data class BlockedNumber(val number: String, val label: String)

data class CallEvent(val time: Long, val number: String, val blocked: Boolean, val reason: String)

data class DnsEvent(val time: Long, val domain: String, val app: String, val blocked: Boolean, val note: String = "")

/** A scam warning raised by message watch. */
data class Alert(
    val time: Long,
    val source: String,
    val title: String,
    val text: String,
    val level: String,
    val score: Int,
    val reason: String,
)

/** One stretch of microphone or camera use. */
data class SensorEvent(
    val id: Long,
    val sensor: String,
    val start: Long,
    val end: Long?,
    val foregroundApp: String,
    val screenOn: Boolean,
)

/** A measured room in the Wi-Fi house map. */
data class RoomReading(
    val avg: Int,
    val min: Int,
    val max: Int,
    val time: Long,
    val band: String,
    val linkMbps: Int,
)

/** New device alerts settings. */
data class DeviceWatchSettings(
    val enabled: Boolean = false,
    val intervalMinutes: Int = 60,
    val homeGateway: String = "",
    val lastCheck: Long = 0L,
    val lastCount: Int = 0,
)

/** One router check-up result. */
data class SpeedResult(
    val time: Long,
    val downMbps: Double,
    val upMbps: Double,
    val routerMs: Int?,
    val internetMs: Int?,
    val rssi: Int?,
)

/** Everything Gatekeeper remembers, shared between the screens and the background guards. */
object Store {
    const val ANDROID_AUTO = "com.google.android.projection.gearhead"

    /** Left out of the firewall from day one so the car connection always works. */
    val DEFAULT_BYPASS = setOf(ANDROID_AUTO)

    /** Apps the firewall never touches (their traffic skips the VPN completely). */
    val bypassApps = MutableStateFlow<Set<String>>(emptySet())

    /** Step aside automatically while the phone is connected to Android Auto. */
    val autoPauseInCar = MutableStateFlow(true)

    /** True while the firewall is switched on but paused because the car is connected. */
    val vpnPaused = MutableStateFlow(false)

    /** The car's Bluetooth (address to name). When the phone connects to it, the firewall pauses. */
    val carBluetooth = MutableStateFlow<Pair<String, String>?>(null)
    private const val MAX_CALL_LOG = 200
    private const val MAX_DNS_LOG = 400
    private const val MAX_ALERTS = 100
    private const val MAX_SENSOR_LOG = 2000
    /** Mic & camera entries older than this are deleted automatically. */
    const val SENSOR_KEEP_MS = 7L * 24 * 60 * 60 * 1000

    private lateinit var prefs: SharedPreferences

    val callSettings = MutableStateFlow(CallSettings())
    val watchSettings = MutableStateFlow(WatchSettings())
    val blockList = MutableStateFlow<List<BlockedNumber>>(emptyList())
    val callLog = MutableStateFlow<List<CallEvent>>(emptyList())

    val allowDomains = MutableStateFlow<Set<String>>(emptySet())
    val customBlockDomains = MutableStateFlow<Set<String>>(emptySet())
    val dnsLog = MutableStateFlow<List<DnsEvent>>(emptyList())
    /** App name -> trackers blocked today. */
    val trackersToday = MutableStateFlow<Map<String, Int>>(emptyMap())
    val trackersAllTime = MutableStateFlow(0L)
    val vpnRunning = MutableStateFlow(false)
    /** Package names of apps the user has put to sleep (all their lookups blocked). */
    val sleepingApps = MutableStateFlow<Set<String>>(emptySet())
    val checksRun = MutableStateFlow(0)

    val alerts = MutableStateFlow<List<Alert>>(emptyList())
    val sensorLog = MutableStateFlow<List<SensorEvent>>(emptyList())
    /** Hide mic & camera uses shorter than 2 seconds (on by default). */
    val sensorHideShort = MutableStateFlow(true)
    val watchConnected = MutableStateFlow(false)

    val communityNumbers = MutableStateFlow<Set<String>>(emptySet())
    val communityDomains = MutableStateFlow<Set<String>>(emptySet())
    val communitySynced = MutableStateFlow(0L)

    val roomReadings = MutableStateFlow<Map<String, RoomReading>>(emptyMap())
    /** Devices seen on the home network before, as "name|ip" keys. */
    val knownDevices = MutableStateFlow<Set<String>>(emptySet())
    val knownIps = MutableStateFlow<Set<String>>(emptySet())
    val knownNames = MutableStateFlow<Set<String>>(emptySet())
    val deviceWatch = MutableStateFlow(DeviceWatchSettings())
    val speedHistory = MutableStateFlow<List<SpeedResult>>(emptyList())
    val reportsSent = MutableStateFlow(0)

    lateinit var installId: String
        private set

    private var trackerDay = ""
    private var unsavedTrackerHits = 0

    fun init(context: Context) {
        prefs = context.getSharedPreferences("gatekeeper", Context.MODE_PRIVATE)
        installId = prefs.getString("installId", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("installId", it).apply()
        }
        callSettings.value = CallSettings(
            blockWithheld = prefs.getBoolean("blockWithheld", true),
            blockSuspiciousRanges = prefs.getBoolean("blockSuspiciousRanges", true),
            blockInternational = prefs.getBoolean("blockInternational", false),
            blockNonContacts = prefs.getBoolean("blockNonContacts", false),
            blockCommunityNumbers = prefs.getBoolean("blockCommunityNumbers", true),
        )
        watchSettings.value = WatchSettings(
            watchTexts = prefs.getBoolean("watchTexts", true),
            watchEmails = prefs.getBoolean("watchEmails", true),
            logSensors = prefs.getBoolean("logSensors", true),
        )
        blockList.value = readArray("blockList").map {
            BlockedNumber(it.optString("n"), it.optString("l"))
        }
        callLog.value = readArray("callLog").map {
            CallEvent(it.optLong("t"), it.optString("n"), it.optBoolean("b"), it.optString("r"))
        }
        alerts.value = readArray("alerts").map {
            Alert(
                it.optLong("t"), it.optString("s"), it.optString("ti"), it.optString("x"),
                it.optString("l"), it.optInt("sc"), it.optString("r"),
            )
        }
        sensorLog.value = readArray("sensorLog").map {
            SensorEvent(
                it.optLong("id"), it.optString("s"), it.optLong("a"),
                if (it.has("e")) it.optLong("e") else null,
                it.optString("f"), it.optBoolean("on", true),
            )
        }
        sensorHideShort.value = prefs.getBoolean("sensorHideShort", true)
        pruneSensors()
        allowDomains.value = prefs.getStringSet("allowDomains", emptySet())!!.toSet()
        customBlockDomains.value = prefs.getStringSet("customBlockDomains", emptySet())!!.toSet()
        sleepingApps.value = prefs.getStringSet("sleepingApps", emptySet())!!.toSet()
        knownDevices.value = prefs.getStringSet("knownDevices", emptySet())!!.toSet()
        bypassApps.value = prefs.getStringSet("bypassApps", null)?.toSet() ?: DEFAULT_BYPASS
        autoPauseInCar.value = prefs.getBoolean("autoPauseInCar", true)
        carBluetooth.value = prefs.getString("carBtAddr", null)?.let { it to (prefs.getString("carBtName", null) ?: "Car") }
        // v1.4 stored devices as "name|ip"; split those out the first time v1.5 runs.
        knownIps.value = prefs.getStringSet("knownIps", null)?.toSet()
            ?: knownDevices.value.map { it.substringAfterLast('|') }.toSet()
        knownNames.value = prefs.getStringSet("knownNames", null)?.toSet()
            ?: knownDevices.value.map { it.substringBeforeLast('|') }.filter { it.isNotBlank() }.toSet()
        deviceWatch.value = DeviceWatchSettings(
            enabled = prefs.getBoolean("dwEnabled", false),
            intervalMinutes = prefs.getInt("dwInterval", 60),
            homeGateway = prefs.getString("dwGateway", "") ?: "",
            lastCheck = prefs.getLong("dwLastCheck", 0L),
            lastCount = prefs.getInt("dwLastCount", 0),
        )
        speedHistory.value = readArray("speedHistory").map {
            SpeedResult(
                it.optLong("t"), it.optDouble("d"), it.optDouble("u"),
                if (it.has("r")) it.optInt("r") else null,
                if (it.has("i")) it.optInt("i") else null,
                if (it.has("s")) it.optInt("s") else null,
            )
        }
        roomReadings.value = try {
            val o = JSONObject(prefs.getString("roomReadings", "{}") ?: "{}")
            val m = mutableMapOf<String, RoomReading>()
            o.keys().forEach { k ->
                val r = o.getJSONObject(k)
                m[k] = RoomReading(r.optInt("a"), r.optInt("mn"), r.optInt("mx"), r.optLong("t"), r.optString("b"), r.optInt("l"))
            }
            m
        } catch (e: Exception) {
            emptyMap()
        }
        communityNumbers.value = prefs.getStringSet("communityNumbers", emptySet())!!.toSet()
        communityDomains.value = prefs.getStringSet("communityDomains", emptySet())!!.toSet()
        communitySynced.value = prefs.getLong("communitySynced", 0L)
        reportsSent.value = prefs.getInt("reportsSent", 0)
        trackersAllTime.value = prefs.getLong("trackersAllTime", 0L)
        checksRun.value = prefs.getInt("checksRun", 0)
        trackerDay = prefs.getString("trackerDay", "") ?: ""
        val counts = try { JSONObject(prefs.getString("trackersToday", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        val map = mutableMapOf<String, Int>()
        counts.keys().forEach { map[it] = counts.optInt(it) }
        trackersToday.value = if (trackerDay == today()) map else emptyMap()
    }

    // ---------- Calls ----------

    fun updateCallSettings(change: (CallSettings) -> CallSettings) {
        val s = change(callSettings.value)
        callSettings.value = s
        prefs.edit()
            .putBoolean("blockWithheld", s.blockWithheld)
            .putBoolean("blockSuspiciousRanges", s.blockSuspiciousRanges)
            .putBoolean("blockInternational", s.blockInternational)
            .putBoolean("blockNonContacts", s.blockNonContacts)
            .putBoolean("blockCommunityNumbers", s.blockCommunityNumbers)
            .apply()
    }

    fun addBlocked(number: String, label: String) {
        val clean = number.trim()
        if (clean.isEmpty()) return
        val key = PhoneNumbers.normalise(clean)
        blockList.update { list ->
            if (list.any { PhoneNumbers.normalise(it.number) == key }) list
            else listOf(BlockedNumber(clean, label.trim())) + list
        }
        saveBlockList()
    }

    fun removeBlocked(item: BlockedNumber) {
        blockList.update { it - item }
        saveBlockList()
    }

    private fun saveBlockList() {
        val arr = JSONArray()
        blockList.value.forEach { arr.put(JSONObject().put("n", it.number).put("l", it.label)) }
        prefs.edit().putString("blockList", arr.toString()).apply()
    }

    fun logCall(event: CallEvent) {
        callLog.update { (listOf(event) + it).take(MAX_CALL_LOG) }
        val arr = JSONArray()
        callLog.value.forEach {
            arr.put(JSONObject().put("t", it.time).put("n", it.number).put("b", it.blocked).put("r", it.reason))
        }
        prefs.edit().putString("callLog", arr.toString()).apply()
    }

    fun clearCallLog() {
        callLog.value = emptyList()
        prefs.edit().remove("callLog").apply()
    }

    // ---------- Message watch ----------

    fun updateWatchSettings(change: (WatchSettings) -> WatchSettings) {
        val s = change(watchSettings.value)
        watchSettings.value = s
        prefs.edit()
            .putBoolean("watchTexts", s.watchTexts)
            .putBoolean("watchEmails", s.watchEmails)
            .putBoolean("logSensors", s.logSensors)
            .apply()
    }

    fun addAlert(alert: Alert) {
        alerts.update { (listOf(alert) + it).take(MAX_ALERTS) }
        val arr = JSONArray()
        alerts.value.forEach {
            arr.put(
                JSONObject().put("t", it.time).put("s", it.source).put("ti", it.title).put("x", it.text)
                    .put("l", it.level).put("sc", it.score).put("r", it.reason)
            )
        }
        prefs.edit().putString("alerts", arr.toString()).apply()
    }

    fun clearAlerts() {
        alerts.value = emptyList()
        prefs.edit().remove("alerts").apply()
    }

    // ---------- Microphone & camera ----------

    fun sensorStart(sensor: String, foregroundApp: String, screenOn: Boolean): Long {
        val id = System.nanoTime()
        val cutoff = System.currentTimeMillis() - SENSOR_KEEP_MS
        sensorLog.update {
            (listOf(SensorEvent(id, sensor, System.currentTimeMillis(), null, foregroundApp, screenOn)) + it)
                .filter { e -> e.end == null || e.start >= cutoff }
                .take(MAX_SENSOR_LOG)
        }
        saveSensors()
        return id
    }

    fun sensorEnd(id: Long) {
        val now = System.currentTimeMillis()
        sensorLog.update { list -> list.map { if (it.id == id && it.end == null) it.copy(end = now) else it } }
        saveSensors()
    }

    /** Closes any entries left open if the phone or app restarted mid-use. */
    fun closeOpenSensors() {
        val now = System.currentTimeMillis()
        sensorLog.update { list -> list.map { if (it.end == null) it.copy(end = now) else it } }
        saveSensors()
    }

    /** Clears the log; pass "Camera" or "Microphone" to clear just that one. Anything in use now is kept. */
    fun clearSensors(sensor: String? = null) {
        sensorLog.update { list -> list.filter { it.end == null || (sensor != null && it.sensor != sensor) } }
        saveSensors()
    }

    /** Deletes entries older than 7 days. Runs when the app starts and when the log is opened. */
    fun pruneSensors() {
        val cutoff = System.currentTimeMillis() - SENSOR_KEEP_MS
        val before = sensorLog.value
        val after = before.filter { it.end == null || it.start >= cutoff }
        if (after.size != before.size) {
            sensorLog.value = after
            saveSensors()
        }
    }

    fun setSensorHideShort(on: Boolean) {
        sensorHideShort.value = on
        prefs.edit().putBoolean("sensorHideShort", on).apply()
    }

    private fun saveSensors() {
        val arr = JSONArray()
        sensorLog.value.forEach {
            val o = JSONObject().put("id", it.id).put("s", it.sensor).put("a", it.start)
                .put("f", it.foregroundApp).put("on", it.screenOn)
            if (it.end != null) o.put("e", it.end)
            arr.put(o)
        }
        prefs.edit().putString("sensorLog", arr.toString()).apply()
    }

    // ---------- Community reports ----------

    fun setCommunity(numbers: Set<String>, domains: Set<String>) {
        communityNumbers.value = numbers
        communityDomains.value = domains
        communitySynced.value = System.currentTimeMillis()
        prefs.edit()
            .putStringSet("communityNumbers", numbers)
            .putStringSet("communityDomains", domains)
            .putLong("communitySynced", communitySynced.value)
            .apply()
    }

    fun addCommunityLocally(type: String, value: String) {
        if (type == "number") communityNumbers.update { it + value } else communityDomains.update { it + value }
        reportsSent.update { it + 1 }
        prefs.edit()
            .putStringSet("communityNumbers", communityNumbers.value)
            .putStringSet("communityDomains", communityDomains.value)
            .putInt("reportsSent", reportsSent.value)
            .apply()
    }

    // ---------- Wi-Fi ----------

    fun saveRoomReading(roomId: String, reading: RoomReading?) {
        roomReadings.update { if (reading == null) it - roomId else it + (roomId to reading) }
        val o = JSONObject()
        roomReadings.value.forEach { (k, r) ->
            o.put(k, JSONObject().put("a", r.avg).put("mn", r.min).put("mx", r.max).put("t", r.time).put("b", r.band).put("l", r.linkMbps))
        }
        prefs.edit().putString("roomReadings", o.toString()).apply()
    }

    fun clearRoomReadings() {
        roomReadings.value = emptyMap()
        prefs.edit().remove("roomReadings").apply()
    }

    fun rememberDevices(keys: Collection<String>, ips: Collection<String>, names: Collection<String>) {
        knownDevices.update { it + keys }
        knownIps.update { it + ips }
        knownNames.update { it + names }
        prefs.edit()
            .putStringSet("knownDevices", knownDevices.value)
            .putStringSet("knownIps", knownIps.value)
            .putStringSet("knownNames", knownNames.value)
            .apply()
    }

    /** Forget every device, so the next scan becomes the new "normal". */
    fun forgetDevices() {
        knownDevices.value = emptySet()
        knownIps.value = emptySet()
        knownNames.value = emptySet()
        prefs.edit().remove("knownDevices").putStringSet("knownIps", emptySet()).putStringSet("knownNames", emptySet()).apply()
    }

    fun setBypass(pkg: String, bypass: Boolean) {
        if (pkg.isBlank()) return
        bypassApps.update { if (bypass) it + pkg else it - pkg }
        prefs.edit().putStringSet("bypassApps", bypassApps.value).apply()
    }

    fun setAutoPauseInCar(on: Boolean) {
        autoPauseInCar.value = on
        prefs.edit().putBoolean("autoPauseInCar", on).apply()
    }

    fun setCarBluetooth(address: String?, name: String?) {
        carBluetooth.value = address?.let { it to (name ?: "Car") }
        prefs.edit().putString("carBtAddr", address).putString("carBtName", name).apply()
    }

    fun updateDeviceWatch(change: (DeviceWatchSettings) -> DeviceWatchSettings) {
        deviceWatch.update(change)
        val s = deviceWatch.value
        prefs.edit()
            .putBoolean("dwEnabled", s.enabled)
            .putInt("dwInterval", s.intervalMinutes)
            .putString("dwGateway", s.homeGateway)
            .putLong("dwLastCheck", s.lastCheck)
            .putInt("dwLastCount", s.lastCount)
            .apply()
    }

    fun markDeviceCheck(time: Long, count: Int) = updateDeviceWatch { it.copy(lastCheck = time, lastCount = count) }

    fun addSpeedResult(r: SpeedResult) {
        speedHistory.update { listOf(r) + it } // every test is kept
        val arr = JSONArray()
        speedHistory.value.forEach { x ->
            val o = JSONObject().put("t", x.time).put("d", x.downMbps).put("u", x.upMbps)
            x.routerMs?.let { o.put("r", it) }
            x.internetMs?.let { o.put("i", it) }
            x.rssi?.let { o.put("s", it) }
            arr.put(o)
        }
        prefs.edit().putString("speedHistory", arr.toString()).apply()
    }

    // ---------- Trackers ----------

    fun allowDomain(domain: String) {
        allowDomains.update { it + domain }
        customBlockDomains.update { it - domain }
        saveDomains()
    }

    fun blockDomain(domain: String) {
        customBlockDomains.update { it + domain }
        allowDomains.update { it - domain }
        saveDomains()
    }

    fun resetDomain(domain: String) {
        allowDomains.update { it - domain }
        customBlockDomains.update { it - domain }
        saveDomains()
    }

    private fun saveDomains() {
        prefs.edit()
            .putStringSet("allowDomains", allowDomains.value)
            .putStringSet("customBlockDomains", customBlockDomains.value)
            .apply()
    }

    fun setSleeping(pkg: String, asleep: Boolean) {
        if (pkg.isBlank()) return
        sleepingApps.update { if (asleep) it + pkg else it - pkg }
        prefs.edit().putStringSet("sleepingApps", sleepingApps.value).apply()
    }

    fun recordDns(domain: String, app: String, blocked: Boolean, countAsTracker: Boolean = blocked, note: String = "") {
        dnsLog.update { (listOf(DnsEvent(System.currentTimeMillis(), domain, app, blocked, note)) + it).take(MAX_DNS_LOG) }
        if (!blocked || !countAsTracker) return
        synchronized(this) {
            val day = today()
            if (day != trackerDay) {
                trackerDay = day
                trackersToday.value = emptyMap()
            }
            trackersToday.update { it + (app to ((it[app] ?: 0) + 1)) }
            trackersAllTime.update { it + 1 }
            unsavedTrackerHits++
            if (unsavedTrackerHits >= 10) flushTrackers()
        }
    }

    fun flushTrackers() {
        synchronized(this) {
            unsavedTrackerHits = 0
            val obj = JSONObject()
            trackersToday.value.forEach { (k, v) -> obj.put(k, v) }
            prefs.edit()
                .putString("trackerDay", trackerDay)
                .putString("trackersToday", obj.toString())
                .putLong("trackersAllTime", trackersAllTime.value)
                .apply()
        }
    }

    fun clearDnsLog() {
        dnsLog.value = emptyList()
    }

    fun resetTrackersToday() {
        synchronized(this) {
            trackersToday.value = emptyMap()
            flushTrackers()
        }
    }

    // ---------- Checks ----------

    fun countCheck() {
        checksRun.update { it + 1 }
        prefs.edit().putInt("checksRun", checksRun.value).apply()
    }

    // ---------- Helpers ----------

    private fun readArray(key: String): List<JSONObject> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getJSONObject(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun today(): String = LocalDate.now().toString()

    fun isToday(time: Long): Boolean =
        Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
}
