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

data class DnsEvent(val time: Long, val domain: String, val app: String, val blocked: Boolean)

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

/** Everything Gatekeeper remembers, shared between the screens and the background guards. */
object Store {
    private const val MAX_CALL_LOG = 200
    private const val MAX_DNS_LOG = 400
    private const val MAX_ALERTS = 100
    private const val MAX_SENSOR_LOG = 200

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
    val checksRun = MutableStateFlow(0)

    val alerts = MutableStateFlow<List<Alert>>(emptyList())
    val sensorLog = MutableStateFlow<List<SensorEvent>>(emptyList())
    val watchConnected = MutableStateFlow(false)

    val communityNumbers = MutableStateFlow<Set<String>>(emptySet())
    val communityDomains = MutableStateFlow<Set<String>>(emptySet())
    val communitySynced = MutableStateFlow(0L)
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
        allowDomains.value = prefs.getStringSet("allowDomains", emptySet())!!.toSet()
        customBlockDomains.value = prefs.getStringSet("customBlockDomains", emptySet())!!.toSet()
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
        sensorLog.update {
            (listOf(SensorEvent(id, sensor, System.currentTimeMillis(), null, foregroundApp, screenOn)) + it)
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

    fun clearSensors() {
        sensorLog.value = emptyList()
        prefs.edit().remove("sensorLog").apply()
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

    fun recordDns(domain: String, app: String, blocked: Boolean) {
        dnsLog.update { (listOf(DnsEvent(System.currentTimeMillis(), domain, app, blocked)) + it).take(MAX_DNS_LOG) }
        if (!blocked) return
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
