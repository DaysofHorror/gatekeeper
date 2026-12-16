package uk.co.bedroomcodestudios.gatekeeper.vpn

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uk.co.bedroomcodestudios.gatekeeper.data.Alert
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.watch.Alerts
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A free, public list of dangerous websites. */
data class ThreatSource(
    val id: String,
    val name: String,
    val detail: String,
    val kind: String,          // shown on the block notice, e.g. "phishing"
    val urls: List<String>,    // first that works wins (mirrors)
    val credit: String,
)

data class SourceState(val enabled: Boolean, val count: Int, val updated: Long, val error: String?)

data class ThreatHit(val time: Long, val domain: String, val app: String, val source: String)

/**
 * Scam & malware protection: free, regularly updated lists of phishing, scam and malware
 * websites, checked by the firewall on every lookup. A bad link is stopped in any app
 * (texts, WhatsApp, email, the browser) before the page can load.
 */
object ThreatLists {
    val sources = listOf(
        ThreatSource(
            "tif", "Threat intelligence",
            "Malware, phishing, scams and crypto-jacking, gathered from dozens of security feeds.",
            "dangerous",
            listOf(
                "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/domains/tif.mini.txt",
                "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/tif.mini.txt",
            ),
            "HaGeZi DNS Blocklists (GPL-3.0)",
        ),
        ThreatSource(
            "fake", "Fake shops & scams",
            "Fake online shops, scam investment sites and other traps.",
            "scam",
            listOf(
                "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/domains/fake.txt",
                "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/fake.txt",
            ),
            "HaGeZi DNS Blocklists (GPL-3.0)",
        ),
        ThreatSource(
            "phish", "Phishing sites",
            "Fake bank, delivery and login pages reported to PhishTank and OpenPhish. Updated twice a day.",
            "phishing",
            listOf(
                "https://malware-filter.pages.dev/phishing-filter-domains.txt",
                "https://phishing-filter.pages.dev/phishing-filter-domains.txt",
            ),
            "Phishing URL Blocklist by curbengh (CC0/CC BY-SA)",
        ),
        ThreatSource(
            "army", "Phishing Army",
            "Another large phishing list, from a separate set of sources.",
            "phishing",
            listOf("https://phishing.army/download/phishing_army_blocklist_extended.txt"),
            "Phishing Army by Andrea Draghetti (CC BY-NC 4.0)",
        ),
        ThreatSource(
            "urlhaus", "Malware downloads",
            "Sites currently spreading viruses and ransomware, from abuse.ch URLhaus. Updated twice a day.",
            "malware",
            listOf(
                "https://malware-filter.pages.dev/urlhaus-filter-domains-online.txt",
                "https://urlhaus-filter.pages.dev/urlhaus-filter-domains-online.txt",
            ),
            "URLhaus Malicious URL Blocklist by curbengh (CC0)",
        ),
    )

    /**
     * Never blocked, even if a list includes them, so a bad list entry can't break the phone
     * or Gatekeeper. Your own Allow list also always wins.
     */
    private val neverBlock = setOf(
        "google.com", "googleapis.com", "gstatic.com", "android.com", "samsung.com", "samsungcloud.com",
        "samsungapps.com", "apple.com", "microsoft.com", "github.com", "githubusercontent.com",
        "cloudflare.com", "jsdelivr.net", "bedroomcodestudios.co.uk", "whatsapp.net", "whatsapp.com",
    )

    private const val JOB_ID = 4715
    private const val DAY = 24L * 60 * 60 * 1000

    private lateinit var prefs: SharedPreferences
    private var dir: File? = null

    /** domain -> index into [sources]. */
    @Volatile
    private var domains: HashMap<String, Byte> = HashMap()

    val enabled = MutableStateFlow(true)
    val state = MutableStateFlow<Map<String, SourceState>>(emptyMap())
    val total = MutableStateFlow(0)
    val updating = MutableStateFlow(false)
    val recent = MutableStateFlow<List<ThreatHit>>(emptyList())
    val blockedCount = MutableStateFlow(0)
    private val lastNotified = HashMap<String, Long>()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("threats", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "threats").apply { mkdirs() }
        enabled.value = prefs.getBoolean("on", true)
        blockedCount.value = prefs.getInt("blocked", 0)
        state.value = sources.associate { s ->
            s.id to SourceState(prefs.getBoolean("en_${s.id}", true), prefs.getInt("n_${s.id}", 0), prefs.getLong("u_${s.id}", 0L), prefs.getString("e_${s.id}", null))
        }
        recent.value = try {
            val arr = JSONArray(prefs.getString("recent", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ThreatHit(o.optLong("t"), o.optString("d"), o.optString("a"), o.optString("s"))
            }
        } catch (e: Exception) { emptyList() }
    }

    // ---------------------------------------------------------- Loading

    /** Reads the saved lists into memory. Call off the main thread. */
    fun load(context: Context) {
        init(context)
        val map = HashMap<String, Byte>(400_000)
        sources.forEachIndexed { i, s ->
            if (state.value[s.id]?.enabled != true) return@forEachIndexed
            val f = File(dir, "${s.id}.txt")
            if (!f.exists()) return@forEachIndexed
            try {
                f.bufferedReader().useLines { lines -> lines.forEach { if (it.isNotEmpty()) map.putIfAbsent(it, i.toByte()) } }
            } catch (e: Exception) {
            }
        }
        domains = map
        total.value = map.size
    }

    @Volatile
    private var loading = false

    /** Loads the lists once (in the background), or downloads them the first time. */
    fun ensureLoaded(context: Context) {
        init(context)
        if (domains.isNotEmpty() || loading) return
        loading = true
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val never = state.value.values.all { it.updated == 0L }
                if (never) update(context, force = true) else load(context)
            } catch (e: Exception) {
            } finally {
                loading = false
            }
        }
    }

    // ---------------------------------------------------------- Matching

    /** The list a domain (or any parent of it) is on, or null if it's safe or allowed. */
    fun match(domain: String): ThreatSource? {
        if (!enabled.value) return null
        val map = domains
        if (map.isEmpty()) return null
        val allow = Store.allowDomains.value
        var d = domain.lowercase().trimEnd('.')
        var found: Byte? = null
        while (d.isNotEmpty()) {
            if (d in allow || d in neverBlock) return null
            if (found == null) map[d]?.let { found = it }
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
        }
        return found?.let { sources.getOrNull(it.toInt()) }
    }

    /** Called by the firewall after blocking. Records it and warns (once per site every 10 min). */
    fun onBlocked(context: Context, domain: String, app: String, source: ThreatSource) {
        val now = System.currentTimeMillis()
        blockedCount.update { it + 1 }
        recent.update { (listOf(ThreatHit(now, domain, app, source.name)) + it).take(50) }
        val notify: Boolean
        synchronized(lastNotified) {
            notify = now - (lastNotified[domain] ?: 0L) > 10 * 60_000
            if (notify) lastNotified[domain] = now
        }
        if (!notify) return
        save()
        val heading = "Blocked a ${source.kind} website"
        val body = "$app tried to open $domain, which is on the ${source.name.lowercase()} list. Gatekeeper stopped it before it loaded."
        Store.addAlert(Alert(now, "Firewall", heading, domain, "danger", 100, "On the ${source.name} list"))
        Alerts.show(context, 9000 + (domain.hashCode() and 0x3FF), heading, body, "https://$domain")
    }

    private fun save() {
        val arr = JSONArray()
        recent.value.forEach { arr.put(JSONObject().put("t", it.time).put("d", it.domain).put("a", it.app).put("s", it.source)) }
        prefs.edit().putString("recent", arr.toString()).putInt("blocked", blockedCount.value).apply()
    }

    // ---------------------------------------------------------- Settings

    fun setEnabled(on: Boolean) {
        enabled.value = on
        prefs.edit().putBoolean("on", on).apply()
    }

    suspend fun setSourceEnabled(context: Context, id: String, on: Boolean) {
        prefs.edit().putBoolean("en_$id", on).apply()
        state.update { m -> m + (id to (m[id] ?: SourceState(on, 0, 0, null)).copy(enabled = on)) }
        if (on && (state.value[id]?.count ?: 0) == 0) update(context, force = true)
        else withContext(Dispatchers.IO) { load(context) }
    }

    fun clearRecent() {
        recent.value = emptyList()
        save()
    }

    // ---------------------------------------------------------- Updating

    /** Downloads any list older than a day (or all, if [force]). Gatekeeper itself bypasses the firewall, so this always works. */
    suspend fun update(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        init(context)
        if (updating.value) return@withContext
        updating.value = true
        try {
            for (s in sources) {
                val st = state.value[s.id] ?: continue
                if (!st.enabled) continue
                if (!force && System.currentTimeMillis() - st.updated < DAY) continue
                var count = -1
                var error: String? = null
                for (url in s.urls) {
                    try {
                        count = download(url, File(dir, "${s.id}.txt"))
                        error = null
                        break
                    } catch (e: Exception) {
                        error = e.message ?: "Download failed"
                    }
                }
                val now = System.currentTimeMillis()
                val newState = if (count >= 0) SourceState(true, count, now, null) else st.copy(error = error)
                state.update { it + (s.id to newState) }
                prefs.edit()
                    .putInt("n_${s.id}", newState.count).putLong("u_${s.id}", newState.updated)
                    .putString("e_${s.id}", newState.error).apply()
            }
            load(context)
        } finally {
            updating.value = false
        }
    }

    /** Downloads one list, cleans it to one domain per line, and returns how many it holds. */
    private fun download(url: String, out: File): Int {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Gatekeeper/1.7 (personal Android app)")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("Server said ${c.responseCode}")
            val tmp = File(out.parentFile, out.name + ".tmp")
            var n = 0
            tmp.bufferedWriter().use { w ->
                c.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val d = clean(raw) ?: return@forEach
                        w.write(d)
                        w.write("\n")
                        n++
                    }
                }
            }
            if (n < 10) throw IllegalStateException("List looked empty")
            if (!tmp.renameTo(out)) {
                out.delete()
                tmp.renameTo(out)
            }
            return n
        } finally {
            c.disconnect()
        }
    }

    private val ipLike = Regex("^[0-9.:]+$")

    /** Handles plain domain lists, hosts files ("0.0.0.0 bad.com") and adblock style ("||bad.com^"). */
    private fun clean(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty() || s[0] == '#' || s[0] == '!') return null
        s = s.substringBefore('#').trim()
        if (s.startsWith("0.0.0.0 ") || s.startsWith("127.0.0.1 ")) s = s.substringAfter(' ').trim()
        s = s.removePrefix("||").removeSuffix("^").removePrefix("*.").removePrefix(".").lowercase()
        if (s.contains(' ') || s.contains('/') || !s.contains('.')) return null
        if (ipLike.matches(s)) return null
        if (s == "localhost" || s.endsWith(".local")) return null
        return s
    }

    // ---------------------------------------------------------- Daily refresh

    fun ensureScheduled(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, ThreatUpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(DAY / 2, 2L * 60 * 60 * 1000)
            .setPersisted(true)
            .build()
        try { js.schedule(job) } catch (e: Exception) {}
    }
}

class ThreatUpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            try { ThreatLists.update(applicationContext) } catch (e: Exception) {}
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
