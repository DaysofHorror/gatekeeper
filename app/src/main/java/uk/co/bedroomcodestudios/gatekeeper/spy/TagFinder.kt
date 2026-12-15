package uk.co.bedroomcodestudios.gatekeeper.spy

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

enum class TagKind(val label: String, val tip: String) {
    APPLE("Apple AirTag / Find My", "Check bags, coat pockets, under car seats and in the boot. AirTags are about the size of a 10p coin."),
    TILE("Tile tracker", "Tiles are small square or credit-card shaped tags. Check wallets, bags and the car."),
    SMARTTAG("Samsung SmartTag", "SmartTags are small rounded squares with a keyring hole. Samsung's SmartThings Find app can make it ring."),
    GOOGLE("Google Find My Device tag", "Covers Chipolo, Pebblebee and similar tags. Android's own settings can make it play a sound."),
    CHIPOLO("Chipolo", "Chipolos are round or card-shaped. Check keys, bags and the car."),
}

/** One time a tracker tag was heard. */
data class TagSighting(
    val id: String,
    val kind: TagKind,
    val rssi: Int,
    val time: Long,
    val lat: Double?,
    val lon: Double?,
    val separated: Boolean,   // AirTags say whether their owner is nearby; others always true
)

/** A tag that seems to be travelling with you. */
data class Follower(val id: String, val kind: TagKind, val first: Long, val last: Long, val times: Int, val metres: Int?, val rssi: Int)

/**
 * Finds Bluetooth tracker tags (AirTags, Tiles, SmartTags, Google network tags) nearby, and
 * warns if the same one keeps turning up with you over time or in different places.
 *
 * Tags change their Bluetooth address now and then for privacy, so a tag hidden on you can
 * occasionally reappear as "new". An AirTag away from its owner keeps the same address for
 * about a day, which is what makes following detectable.
 */
object TagFinder {
    private const val KEEP_MS = 48L * 60 * 60 * 1000

    private val APPLE_ID = 0x004C
    private fun uuid16(hex: String) = ParcelUuid.fromString("0000$hex-0000-1000-8000-00805F9B34FB")
    private val TILE_A = uuid16("FEED")
    private val TILE_B = uuid16("FEEC")
    private val SMARTTAG = uuid16("FD5A")
    private val GOOGLE_FMDN = uuid16("FEAA")
    private val CHIPOLO = uuid16("FE33")

    val sightings = MutableStateFlow<List<TagSighting>>(emptyList())
    val ignored = MutableStateFlow<Set<String>>(emptySet())
    val backgroundWatch = MutableStateFlow(false)
    private var loaded = false

    fun init() {
        if (loaded) return
        loaded = true
        val p = SpyStore.raw()
        ignored.value = p.getStringSet("tagIgnore", emptySet())!!.toSet()
        backgroundWatch.value = p.getBoolean("tagBg", false)
        sightings.value = try {
            val arr = JSONArray(p.getString("tags", "[]"))
            val cutoff = System.currentTimeMillis() - KEEP_MS
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val t = o.optLong("t")
                if (t < cutoff) return@mapNotNull null
                val kind = try { TagKind.valueOf(o.optString("k")) } catch (e: Exception) { return@mapNotNull null }
                TagSighting(
                    o.optString("i"), kind, o.optInt("r"), t,
                    if (o.has("la")) o.optDouble("la") else null,
                    if (o.has("lo")) o.optDouble("lo") else null,
                    o.optBoolean("s", true),
                )
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun save() {
        val arr = JSONArray()
        sightings.value.takeLast(3000).forEach { s ->
            val o = JSONObject().put("i", s.id).put("k", s.kind.name).put("r", s.rssi).put("t", s.time).put("s", s.separated)
            s.lat?.let { o.put("la", it) }
            s.lon?.let { o.put("lo", it) }
            arr.put(o)
        }
        SpyStore.raw().edit().putString("tags", arr.toString()).apply()
    }

    fun setIgnored(id: String, ignore: Boolean) {
        ignored.update { if (ignore) it + id else it - id }
        SpyStore.raw().edit().putStringSet("tagIgnore", ignored.value).apply()
    }

    fun setBackgroundWatch(on: Boolean) {
        backgroundWatch.value = on
        SpyStore.raw().edit().putBoolean("tagBg", on).apply()
    }

    fun clear() {
        sightings.value = emptyList()
        save()
    }

    // ---------------------------------------------------------- Permissions

    fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions(context: Context): Boolean =
        neededPermissions().all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun hasBackgroundLocation(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun bluetoothOn(context: Context): Boolean =
        try { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true } catch (e: Exception) { false }

    // ---------------------------------------------------------- Scanning

    private fun identify(r: ScanResult): Pair<TagKind, Boolean>? {
        val rec = r.scanRecord ?: return null
        rec.getManufacturerSpecificData(APPLE_ID)?.let { d ->
            // 0x12 = Find My "offline finding". Length 0x19 means it's away from its owner.
            if (d.isNotEmpty() && d[0].toInt() == 0x12) {
                val separated = d.size >= 2 && (d[1].toInt() and 0xFF) == 0x19
                return TagKind.APPLE to separated
            }
        }
        val uuids = rec.serviceUuids ?: emptyList()
        val data = rec.serviceData ?: emptyMap()
        if (TILE_A in uuids || TILE_B in uuids || data.containsKey(TILE_A) || data.containsKey(TILE_B)) return TagKind.TILE to true
        if (SMARTTAG in uuids || data.containsKey(SMARTTAG)) return TagKind.SMARTTAG to true
        data[GOOGLE_FMDN]?.let { d -> if (d.isNotEmpty() && (d[0].toInt() == 0x40 || d[0].toInt() == 0x41)) return TagKind.GOOGLE to true }
        if (CHIPOLO in uuids || data.containsKey(CHIPOLO)) return TagKind.CHIPOLO to true
        return null
    }

    private fun filters(): List<ScanFilter> = listOf(
        ScanFilter.Builder().setManufacturerData(APPLE_ID, byteArrayOf(0x12), byteArrayOf(0xFF.toByte())).build(),
        ScanFilter.Builder().setServiceUuid(TILE_A).build(),
        ScanFilter.Builder().setServiceUuid(TILE_B).build(),
        ScanFilter.Builder().setServiceData(SMARTTAG, ByteArray(0)).build(),
        ScanFilter.Builder().setServiceData(GOOGLE_FMDN, ByteArray(0)).build(),
        ScanFilter.Builder().setServiceUuid(CHIPOLO).build(),
    )

    @SuppressLint("MissingPermission")
    private fun lastLocation(context: Context): Location? = try {
        val lm = context.getSystemService(LocationManager::class.java)
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> try { lm?.getLastKnownLocation(p) } catch (e: Exception) { null } }
            .filter { System.currentTimeMillis() - it.time < 20 * 60 * 1000 }
            .maxByOrNull { it.time }
    } catch (e: Exception) { null }

    /**
     * Listens for [ms] milliseconds. [onUpdate] gets the tags heard so far (latest reading each).
     * Background scans must use filters, because Android pauses unfiltered scans with the screen off.
     */
    @SuppressLint("MissingPermission")
    suspend fun scan(context: Context, ms: Long, filtered: Boolean, onUpdate: (List<TagSighting>) -> Unit = {}): List<TagSighting> {
        init()
        if (!hasPermissions(context)) return emptyList()
        val scanner = try { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner } catch (e: Exception) { null }
            ?: return emptyList()
        val loc = lastLocation(context)
        val heard = ConcurrentHashMap<String, TagSighting>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val (kind, separated) = identify(result) ?: return
                val id = result.device?.address ?: return
                heard[id] = TagSighting(id, kind, result.rssi, System.currentTimeMillis(), loc?.latitude, loc?.longitude, separated)
                onUpdate(heard.values.sortedByDescending { it.rssi })
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(0, it) }
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(if (filtered) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(if (filtered) filters() else null, settings, callback)
            delay(ms)
        } catch (e: Exception) {
        } finally {
            try { scanner.stopScan(callback) } catch (e: Exception) {}
        }
        val found = heard.values.toList()
        if (found.isNotEmpty()) {
            val cutoff = System.currentTimeMillis() - KEEP_MS
            sightings.update { (it.filter { s -> s.time >= cutoff } + found) }
            save()
        }
        return found.sortedByDescending { it.rssi }
    }

    // ---------------------------------------------------------- Following?

    /**
     * A tag is "following" if it was heard on at least 3 separate checks spread over
     * 45 minutes or more, or in two places more than 400 m apart. AirTags near their owner
     * (e.g. someone sitting next to you on the bus) are left out.
     */
    fun followers(): List<Follower> {
        val ign = ignored.value
        val dayAgo = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        return sightings.value
            .filter { it.time >= dayAgo && it.id !in ign && it.separated }
            .groupBy { it.id }
            .mapNotNull { (id, list) ->
                val times = list.map { it.time }.sorted()
                val checks = mutableListOf(times.first())
                times.drop(1).forEach { if (it - checks.last() > 5 * 60_000) checks += it }
                val span = times.last() - times.first()
                val located = list.filter { it.lat != null && it.lon != null }
                var maxDist = 0f
                for (i in located.indices) for (j in i + 1 until located.size) {
                    val out = FloatArray(1)
                    Location.distanceBetween(located[i].lat!!, located[i].lon!!, located[j].lat!!, located[j].lon!!, out)
                    if (out[0] > maxDist) maxDist = out[0]
                }
                val following = (checks.size >= 3 && span >= 45 * 60_000) || (checks.size >= 2 && maxDist > 400f)
                if (!following) null
                else Follower(id, list.first().kind, times.first(), times.last(), checks.size, if (located.size >= 2) maxDist.toInt() else null, list.maxByOrNull { it.time }!!.rssi)
            }
            .sortedByDescending { it.last }
    }

    /** Rough distance from signal strength, for the radar. */
    fun distanceLabel(rssi: Int): String = when {
        rssi >= -55 -> "Very close (within 1 m)"
        rssi >= -70 -> "Close (a few metres)"
        rssi >= -85 -> "Nearby (same room or next door)"
        else -> "Far (10 m+)"
    }
}
