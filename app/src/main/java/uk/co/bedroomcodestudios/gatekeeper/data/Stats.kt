package uk.co.bedroomcodestudios.gatekeeper.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.IsoFields

/** One app's tracker behaviour over a period. */
data class AppSummary(
    val app: String,
    val pkg: String,
    val attempts: Int,
    val companies: Map<String, Int>,
    val grade: String,
)

/**
 * Remembers 8 days of firewall activity: lookups per hour, and which apps contacted which
 * tracking companies. Powers the bubble map, app scores, activity graph and weekly report.
 */
object Stats {
    private const val KEEP_DAYS = 8

    private class Day(val date: String) {
        val blocked = IntArray(24)
        val allowed = IntArray(24)
        /** app -> (company -> attempts) */
        val appCompany = HashMap<String, HashMap<String, Int>>()
        /** app -> package name ("" if unknown) */
        val appPkg = HashMap<String, String>()
    }

    private val days = LinkedHashMap<String, Day>()
    private var file: File? = null
    private var appContext: Context? = null
    private var dirty = 0
    private var lastBump = 0L

    /** Bumped (at most every ~1.5s) when the numbers change, so screens can refresh. */
    val version = MutableStateFlow(0)

    /** Set by Stats when the weekly report should be offered (Sunday evening). */
    var onWeeklyReportDue: ((Context) -> Unit)? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        file = File(context.filesDir, "stats.json")
        load()
    }

    fun record(app: String, pkg: String?, blocked: Boolean, company: String?) {
        synchronized(this) {
            val now = LocalDateTime.now()
            val day = dayFor(now.toLocalDate().toString())
            if (blocked) day.blocked[now.hour]++ else day.allowed[now.hour]++
            if (pkg != null || !day.appPkg.containsKey(app)) day.appPkg[app] = pkg ?: ""
            if (company != null) {
                day.appCompany.getOrPut(app) { HashMap() }.merge(company, 1) { a, b -> a + b }
            }
            dirty++
            if (dirty >= 25) save()
        }
        val t = System.currentTimeMillis()
        if (t - lastBump > 1500) {
            lastBump = t
            version.value = version.value + 1
        }
    }

    fun flush() {
        synchronized(this) { save() }
        version.value = version.value + 1
    }

    // ---------- Queries ----------

    private fun recent(n: Int): List<Day> = synchronized(this) {
        val today = LocalDate.now()
        (0 until n).mapNotNull { days[today.minusDays(it.toLong()).toString()] }
    }

    /** Company -> attempts over the last [n] days, biggest first. */
    fun companyTotals(n: Int = 7): List<Pair<String, Int>> {
        val totals = HashMap<String, Int>()
        recent(n).forEach { d -> d.appCompany.values.forEach { m -> m.forEach { (c, v) -> totals.merge(c, v) { a, b -> a + b } } } }
        return totals.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    /** App -> attempts to reach [company] over the last [n] days. */
    fun appsForCompany(company: String, n: Int = 7): List<Pair<String, Int>> {
        val totals = HashMap<String, Int>()
        recent(n).forEach { d -> d.appCompany.forEach { (app, m) -> m[company]?.let { totals.merge(app, it) { a, b -> a + b } } } }
        return totals.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    fun appSummaries(n: Int = 7): List<AppSummary> {
        val companies = HashMap<String, HashMap<String, Int>>()
        val pkgs = HashMap<String, String>()
        recent(n).forEach { d ->
            d.appPkg.forEach { (app, pkg) -> if (pkg.isNotEmpty() || !pkgs.containsKey(app)) pkgs[app] = pkg }
            d.appCompany.forEach { (app, m) ->
                val target = companies.getOrPut(app) { HashMap() }
                m.forEach { (c, v) -> target.merge(c, v) { a, b -> a + b } }
            }
        }
        return pkgs.keys.map { app ->
            val m = companies[app] ?: emptyMap<String, Int>()
            val attempts = m.values.sum()
            AppSummary(app, pkgs[app] ?: "", attempts, m, grade(m.size, attempts))
        }.sortedWith(compareByDescending<AppSummary> { it.companies.size }.thenByDescending { it.attempts })
    }

    fun grade(companies: Int, attempts: Int): String = when {
        companies == 0 -> "A"
        companies <= 1 && attempts < 40 -> "B"
        companies <= 3 -> "C"
        companies <= 6 -> "D"
        else -> "F"
    }

    /** Blocked and allowed lookups per hour. [daysAgo] = 0 for today, 1 for yesterday. */
    fun hourly(daysAgo: Int): Pair<IntArray, IntArray> = synchronized(this) {
        val d = days[LocalDate.now().minusDays(daysAgo.toLong()).toString()]
        (d?.blocked?.copyOf() ?: IntArray(24)) to (d?.allowed?.copyOf() ?: IntArray(24))
    }

    /** Blocked lookups per day for the last [n] days, oldest first, labelled "Mon", "Tue"... */
    fun dailyBlocked(n: Int = 7): List<Pair<String, Int>> = synchronized(this) {
        val today = LocalDate.now()
        (n - 1 downTo 0).map { i ->
            val date = today.minusDays(i.toLong())
            val label = date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
            label to (days[date.toString()]?.blocked?.sum() ?: 0)
        }
    }

    fun blockedTotal(n: Int = 7): Int = recent(n).sumOf { it.blocked.sum() }

    // ---------- Storage ----------

    private fun dayFor(date: String): Day {
        days[date]?.let { return it }
        val d = Day(date)
        days[date] = d
        val keep = (0 until KEEP_DAYS).map { LocalDate.now().minusDays(it.toLong()).toString() }.toSet()
        days.keys.retainAll(keep)
        return d
    }

    private fun save() {
        dirty = 0
        val f = file ?: return
        try {
            val root = JSONObject()
            days.values.forEach { d ->
                val o = JSONObject()
                o.put("b", JSONArray(d.blocked.toList()))
                o.put("a", JSONArray(d.allowed.toList()))
                val ac = JSONObject()
                d.appCompany.forEach { (app, m) ->
                    val mo = JSONObject()
                    m.forEach { (c, v) -> mo.put(c, v) }
                    ac.put(app, mo)
                }
                o.put("ac", ac)
                val ap = JSONObject()
                d.appPkg.forEach { (app, pkg) -> ap.put(app, pkg) }
                o.put("ap", ap)
                root.put(d.date, o)
            }
            f.writeText(root.toString())
        } catch (e: Exception) {
        }
        checkWeeklyReport()
    }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val root = JSONObject(f.readText())
            synchronized(this) {
                days.clear()
                root.keys().forEach { date ->
                    val o = root.getJSONObject(date)
                    val d = Day(date)
                    val b = o.optJSONArray("b")
                    val a = o.optJSONArray("a")
                    for (h in 0 until 24) {
                        d.blocked[h] = b?.optInt(h) ?: 0
                        d.allowed[h] = a?.optInt(h) ?: 0
                    }
                    o.optJSONObject("ac")?.let { ac ->
                        ac.keys().forEach { app ->
                            val mo = ac.getJSONObject(app)
                            val m = HashMap<String, Int>()
                            mo.keys().forEach { c -> m[c] = mo.optInt(c) }
                            d.appCompany[app] = m
                        }
                    }
                    o.optJSONObject("ap")?.let { ap -> ap.keys().forEach { app -> d.appPkg[app] = ap.optString(app) } }
                    days[date] = d
                }
            }
        } catch (e: Exception) {
        }
    }

    private fun checkWeeklyReport() {
        val ctx = appContext ?: return
        val now = LocalDateTime.now()
        if (now.dayOfWeek != DayOfWeek.SUNDAY || now.hour < 18) return
        val week = "${now.get(IsoFields.WEEK_BASED_YEAR)}-${now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
        val prefs = ctx.getSharedPreferences("gatekeeper", Context.MODE_PRIVATE)
        if (prefs.getString("lastReportWeek", "") == week) return
        prefs.edit().putString("lastReportWeek", week).apply()
        onWeeklyReportDue?.invoke(ctx)
    }
}
