package uk.co.bedroomcodestudios.gatekeeper.xray

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uk.co.bedroomcodestudios.gatekeeper.vpn.Category
import java.io.File
import java.util.zip.ZipFile

/** A tracking kit built into an app. */
data class Sdk(val name: String, val company: String, val category: Category)

data class AppXray(
    val pkg: String,
    val label: String,
    val sdks: List<Sdk>,
    val scannedAt: Long,
    val system: Boolean,
)

/**
 * Looks inside each installed app's code for the tracking kits (SDKs) it has built in, the
 * same way Exodus Privacy does: every SDK has its own code names (like com/appsflyer/…), and
 * an app that contains them ships that tracker. Runs entirely on the phone.
 */
object SdkScanner {
    private class Sig(val prefix: String, val sdk: Sdk)

    /** Byte trie of code-name prefixes, so millions of names can be checked quickly. */
    private class Node {
        val next = arrayOfNulls<Node>(128)
        var sig = -1
    }

    private var sigs: List<Sig> = emptyList()
    private var root = Node()
    private var cacheFile: File? = null

    /** pkg -> result, for every app scanned so far. */
    val results = MutableStateFlow<Map<String, AppXray>>(emptyMap())
    val lastFullScan = MutableStateFlow(0L)

    fun init(context: Context) {
        if (sigs.isNotEmpty()) return
        val list = mutableListOf<Sig>()
        try {
            context.assets.open("sdks.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.isBlank() || line.startsWith("#")) return@forEach
                    val p = line.split('|')
                    if (p.size < 4) return@forEach
                    val cat = try { Category.valueOf(p[3].trim()) } catch (e: Exception) { Category.ANALYTICS }
                    list += Sig(p[0].trim(), Sdk(p[1].trim(), p[2].trim(), cat))
                }
            }
        } catch (e: Exception) {
        }
        sigs = list
        root = Node()
        list.forEachIndexed { i, s ->
            var n = root
            for (ch in s.prefix) {
                val c = ch.code and 0x7F
                n = n.next[c] ?: Node().also { n.next[c] = it }
            }
            n.sig = i
        }
        cacheFile = File(context.filesDir, "xray.json")
        loadCache()
    }

    val signatureCount: Int get() = sigs.size

    // ---------------------------------------------------------- Scanning

    /** Every app that a person installed, plus updated phone apps. */
    fun scannableApps(context: Context): List<ApplicationInfo> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val all = try { pm.getInstalledApplications(0) } catch (e: Exception) { emptyList() }
        return all.filter { a ->
            a.packageName != context.packageName &&
                ((a.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || (a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
        }
    }

    suspend fun scanAll(context: Context, onProgress: (done: Int, total: Int, current: String) -> Unit) = withContext(Dispatchers.IO) {
        init(context)
        val pm = context.packageManager
        val apps = scannableApps(context)
        val keep = apps.map { it.packageName }.toSet()
        results.update { it.filterKeys { k -> k in keep } }
        apps.forEachIndexed { i, a ->
            val label = try { pm.getApplicationLabel(a).toString() } catch (e: Exception) { a.packageName }
            onProgress(i, apps.size, label)
            val updated = lastUpdate(pm, a.packageName)
            val cached = results.value[a.packageName]
            if (cached == null || cached.scannedAt < updated) {
                val found = scanApk(a)
                results.update { it + (a.packageName to AppXray(a.packageName, label, found, System.currentTimeMillis(), (a.flags and ApplicationInfo.FLAG_SYSTEM) != 0)) }
            }
        }
        onProgress(apps.size, apps.size, "")
        lastFullScan.value = System.currentTimeMillis()
        saveCache()
    }

    suspend fun scanOne(context: Context, pkg: String): AppXray? = withContext(Dispatchers.IO) {
        init(context)
        val pm = context.packageManager
        val a = try { pm.getApplicationInfo(pkg, 0) } catch (e: Exception) { return@withContext null }
        val label = try { pm.getApplicationLabel(a).toString() } catch (e: Exception) { pkg }
        val r = AppXray(pkg, label, scanApk(a), System.currentTimeMillis(), (a.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
        results.update { it + (pkg to r) }
        saveCache()
        r
    }

    private fun lastUpdate(pm: PackageManager, pkg: String): Long =
        try { pm.getPackageInfo(pkg, 0).lastUpdateTime } catch (e: Exception) { 0L }

    private fun scanApk(a: ApplicationInfo): List<Sdk> {
        val found = BooleanArray(sigs.size)
        val paths = listOfNotNull(a.sourceDir) + (a.splitSourceDirs?.toList() ?: emptyList())
        for (path in paths) {
            try {
                ZipFile(path).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        val n = e.name
                        if (!n.startsWith("classes") || !n.endsWith(".dex") || n.contains('/')) continue
                        val bytes = zip.getInputStream(e).use { it.readBytes() }
                        scanDex(bytes, found)
                    }
                }
            } catch (e: Exception) {
            } catch (e: OutOfMemoryError) {
            }
        }
        return sigs.indices.filter { found[it] }.map { sigs[it].sdk }.distinctBy { it.name }
    }

    private fun u32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    /** Reads the DEX string table and checks every class name ("Lcom/…;") against the trie. */
    private fun scanDex(b: ByteArray, found: BooleanArray) {
        if (b.size < 0x70 || b[0] != 'd'.code.toByte() || b[1] != 'e'.code.toByte() || b[2] != 'x'.code.toByte()) return
        val count = u32(b, 0x38)
        val idsOff = u32(b, 0x3C)
        if (count <= 0 || idsOff <= 0 || idsOff + count.toLong() * 4 > b.size) return
        for (i in 0 until count) {
            var p = u32(b, idsOff + i * 4)
            if (p <= 0 || p >= b.size) continue
            // Skip the ULEB128 length.
            while (p < b.size && (b[p].toInt() and 0x80) != 0) p++
            p++
            if (p >= b.size || b[p] != 'L'.code.toByte()) continue
            p++
            // Walk as far as the name matches; the longest matching prefix wins.
            var n: Node? = root
            var best = -1
            while (p < b.size && n != null) {
                val c = b[p].toInt()
                if (c <= 0) break // end of string, or a non-ASCII byte
                n = n.next[c]
                if (n != null && n.sig >= 0) best = n.sig
                p++
            }
            if (best >= 0) found[best] = true
        }
    }

    // ---------------------------------------------------------- Cache

    private fun saveCache() {
        val f = cacheFile ?: return
        try {
            val o = JSONObject()
            results.value.values.forEach { r ->
                o.put(r.pkg, JSONObject()
                    .put("l", r.label).put("t", r.scannedAt).put("s", r.system)
                    .put("k", JSONArray(r.sdks.map { it.name })))
            }
            JSONObject().put("apps", o).put("full", lastFullScan.value).toString().let { f.writeText(it) }
        } catch (e: Exception) {
        }
    }

    private fun loadCache() {
        val f = cacheFile ?: return
        if (!f.exists()) return
        try {
            val root = JSONObject(f.readText())
            lastFullScan.value = root.optLong("full")
            val apps = root.optJSONObject("apps") ?: return
            val byName = sigs.associate { it.sdk.name to it.sdk }
            val m = mutableMapOf<String, AppXray>()
            apps.keys().forEach { pkg ->
                val a = apps.getJSONObject(pkg)
                val arr = a.optJSONArray("k") ?: JSONArray()
                val sdks = (0 until arr.length()).mapNotNull { byName[arr.optString(it)] }
                m[pkg] = AppXray(pkg, a.optString("l", pkg), sdks, a.optLong("t"), a.optBoolean("s"))
            }
            results.value = m
        } catch (e: Exception) {
        }
    }
}
