package uk.co.bedroomcodestudios.gatekeeper.net

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import uk.co.bedroomcodestudios.gatekeeper.data.PhoneNumbers
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Shared scam reports. Users report numbers and scam web addresses; everyone downloads the
 * combined list. Only the number or the website name is sent, never message text or contacts.
 */
object Community {
    const val BASE_URL = "https://bedroomcodestudios.co.uk/gatekeeper/api"
    private const val SYNC_EVERY_MS = 6 * 60 * 60 * 1000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun cleanDomain(host: String): String = host.lowercase().trim().trimEnd('.').removePrefix("www.")

    fun cleanNumber(raw: String): String = PhoneNumbers.normalise(raw)

    /** type = "number" or "link". */
    fun report(type: String, rawValue: String, reason: String, done: (Boolean) -> Unit = {}) {
        val value = if (type == "number") cleanNumber(rawValue) else cleanDomain(rawValue)
        if (value.length < 3) {
            done(false)
            return
        }
        Store.addCommunityLocally(type, value)
        worker.execute {
            val ok = try {
                val body = JSONObject()
                    .put("type", type)
                    .put("value", value)
                    .put("reason", reason.take(120))
                    .put("reporter", Store.installId)
                    .toString()
                val conn = (URL("$BASE_URL/report.php").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("User-Agent", "Gatekeeper-Android")
                }
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                conn.disconnect()
                code in 200..299
            } catch (e: Exception) {
                false
            }
            main.post { done(ok) }
        }
    }

    fun sync(force: Boolean = false, done: (Boolean) -> Unit = {}) {
        if (!force && System.currentTimeMillis() - Store.communitySynced.value < SYNC_EVERY_MS) {
            done(true)
            return
        }
        worker.execute {
            val ok = try {
                val conn = (URL("$BASE_URL/feed.php").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "Gatekeeper-Android")
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(text)
                val numbers = toSet(json.optJSONArray("numbers")).map { cleanNumber(it) }.toSet()
                val domains = toSet(json.optJSONArray("domains")).map { cleanDomain(it) }.toSet()
                Store.setCommunity(numbers, domains)
                true
            } catch (e: Exception) {
                false
            }
            main.post { done(ok) }
        }
    }

    private fun toSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
    }
}
