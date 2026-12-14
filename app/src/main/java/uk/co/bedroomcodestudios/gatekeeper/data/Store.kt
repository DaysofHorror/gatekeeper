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

data class CallSettings(
    val blockWithheld: Boolean = true,
    val blockSuspiciousRanges: Boolean = true,
    val blockInternational: Boolean = false,
    val blockNonContacts: Boolean = false,
)

data class BlockedNumber(val number: String, val label: String)

data class CallEvent(val time: Long, val number: String, val blocked: Boolean, val reason: String)

data class DnsEvent(val time: Long, val domain: String, val app: String, val blocked: Boolean)

/** Everything Gatekeeper remembers, shared between the screens and the background guards. */
object Store {
    private const val MAX_CALL_LOG = 200
    private const val MAX_DNS_LOG = 400

    private lateinit var prefs: SharedPreferences

    val callSettings = MutableStateFlow(CallSettings())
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

    private var trackerDay = ""
    private var unsavedTrackerHits = 0

    fun init(context: Context) {
        prefs = context.getSharedPreferences("gatekeeper", Context.MODE_PRIVATE)
        callSettings.value = CallSettings(
            blockWithheld = prefs.getBoolean("blockWithheld", true),
            blockSuspiciousRanges = prefs.getBoolean("blockSuspiciousRanges", true),
            blockInternational = prefs.getBoolean("blockInternational", false),
            blockNonContacts = prefs.getBoolean("blockNonContacts", false),
        )
        blockList.value = readArray("blockList").map {
            BlockedNumber(it.optString("n"), it.optString("l"))
        }
        callLog.value = readArray("callLog").map {
            CallEvent(it.optLong("t"), it.optString("n"), it.optBoolean("b"), it.optString("r"))
        }
        allowDomains.value = prefs.getStringSet("allowDomains", emptySet())!!.toSet()
        customBlockDomains.value = prefs.getStringSet("customBlockDomains", emptySet())!!.toSet()
        trackersAllTime.value = prefs.getLong("trackersAllTime", 0L)
        checksRun.value = prefs.getInt("checksRun", 0)
        trackerDay = prefs.getString("trackerDay", "") ?: ""
        val counts = JSONObject(prefs.getString("trackersToday", "{}") ?: "{}")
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
            prefs.edit()
                .putString("trackerDay", trackerDay)
                .putString("trackersToday", JSONObject(trackersToday.value as Map<*, *>).toString())
                .putLong("trackersAllTime", trackersAllTime.value)
                .apply()
        }
    }

    fun clearDnsLog() {
        dnsLog.value = emptyList()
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
