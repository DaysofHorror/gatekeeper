package uk.co.bedroomcodestudios.gatekeeper.xray

import android.content.Context
import java.io.File
import java.util.Calendar

/** One time an app tried to reach a tracker. */
data class TrackerHit(
    val time: Long,
    val base: String,      // e.g. "appsflyer.com"
    val company: String,   // e.g. "AppsFlyer"
    val app: String,
    val pkg: String,
    val screenOff: Boolean,
    val blocked: Boolean,
)

data class NightOwl(val app: String, val pkg: String, val screenOff: Int, val total: Int, val companies: Set<String>, val busiestHour: Int)

/**
 * A week of tracker attempts kept on the phone, so you can see a tracker's timeline,
 * which apps call it, how often, and whether it happens while the screen is off.
 * Stored as a small text file (one line per attempt); nothing is sent anywhere.
 */
object TrackerLog {
    private const val KEEP_MS = 8L * 24 * 60 * 60 * 1000
    private var file: File? = null
    private val pending = ArrayList<TrackerHit>()
    private var lastWrite = 0L

    fun init(context: Context) {
        file = File(context.filesDir, "trackerlog.txt")
        trim()
    }

    fun record(hit: TrackerHit) {
        synchronized(this) {
            pending += hit
            val now = System.currentTimeMillis()
            if (pending.size >= 20 || now - lastWrite > 15_000) writePending()
        }
    }

    fun flush() = synchronized(this) { writePending() }

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')

    private fun writePending() {
        val f = file ?: return
        if (pending.isEmpty()) return
        try {
            f.appendText(pending.joinToString("") { h ->
                "${h.time}\t${clean(h.base)}\t${clean(h.company)}\t${clean(h.app)}\t${clean(h.pkg)}\t${if (h.screenOff) 1 else 0}\t${if (h.blocked) 1 else 0}\n"
            })
        } catch (e: Exception) {
        }
        pending.clear()
        lastWrite = System.currentTimeMillis()
    }

    /** Drops anything older than 8 days (runs when the app starts). */
    private fun trim() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val cutoff = System.currentTimeMillis() - KEEP_MS
            val lines = f.readLines()
            val keep = lines.filter { (it.substringBefore('\t').toLongOrNull() ?: 0L) >= cutoff }
            if (keep.size != lines.size) f.writeText(if (keep.isEmpty()) "" else keep.joinToString("\n", postfix = "\n"))
        } catch (e: Exception) {
        }
    }

    /** Every hit in the last [days] days (oldest first). Call off the main thread. */
    fun all(days: Int = 7): List<TrackerHit> {
        flush()
        val f = file ?: return emptyList()
        if (!f.exists()) return emptyList()
        val cutoff = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        return try {
            f.readLines().mapNotNull { line ->
                val p = line.split('\t')
                if (p.size < 7) return@mapNotNull null
                val t = p[0].toLongOrNull() ?: return@mapNotNull null
                if (t < cutoff) return@mapNotNull null
                TrackerHit(t, p[1], p[2], p[3], p[4], p[5] == "1", p[6] == "1")
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun forCompanyOrBase(company: String?, base: String, days: Int = 7): List<TrackerHit> =
        all(days).filter { it.base == base || (company != null && it.company == company) }

    fun forApp(app: String, pkg: String, days: Int = 7): List<TrackerHit> =
        all(days).filter { (pkg.isNotBlank() && it.pkg == pkg) || it.app == app }

    /** Apps that contact trackers while the screen is off. */
    fun nightOwls(days: Int = 7): List<NightOwl> {
        val hits = all(days)
        return hits.groupBy { it.app }.mapNotNull { (app, list) ->
            val off = list.filter { it.screenOff }
            if (off.isEmpty()) return@mapNotNull null
            val hours = IntArray(24)
            val cal = Calendar.getInstance()
            off.forEach { cal.timeInMillis = it.time; hours[cal.get(Calendar.HOUR_OF_DAY)]++ }
            NightOwl(app, list.first().pkg, off.size, list.size, off.map { it.company }.toSet(), hours.indices.maxByOrNull { hours[it] } ?: 0)
        }.sortedByDescending { it.screenOff }
    }

    /** Typical gap between attempts, in minutes, e.g. an app that checks in every 15 minutes. */
    fun typicalGapMinutes(hits: List<TrackerHit>): Int? {
        if (hits.size < 4) return null
        val times = hits.map { it.time }.sorted()
        // Ignore bursts (several lookups within a minute count as one check-in).
        val checkIns = mutableListOf(times.first())
        times.drop(1).forEach { if (it - checkIns.last() > 60_000) checkIns += it }
        if (checkIns.size < 4) return null
        val gaps = checkIns.zipWithNext { a, b -> (b - a) / 60_000 }.sorted()
        return gaps[gaps.size / 2].toInt().coerceAtLeast(1)
    }

    /** Attempts per hour of the day, for the 24-hour strip. */
    fun byHour(hits: List<TrackerHit>): Pair<IntArray, IntArray> {
        val on = IntArray(24)
        val off = IntArray(24)
        val cal = Calendar.getInstance()
        hits.forEach {
            cal.timeInMillis = it.time
            val h = cal.get(Calendar.HOUR_OF_DAY)
            if (it.screenOff) off[h]++ else on[h]++
        }
        return on to off
    }
}
