package uk.co.bedroomcodestudios.gatekeeper.spy

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** An app that gained access to something sensitive (or was newly installed with it). */
data class PermChange(
    val time: Long,
    val pkg: String,
    val label: String,
    val newApp: Boolean,
    val gained: List<String>,  // Access labels, e.g. "Microphone"
)

/** Spy check settings and history, kept separate from the main store. */
object SpyStore {
    private lateinit var prefs: SharedPreferences

    /** Apps the user has said they trust; they're shown but never alerted on. */
    val trusted = MutableStateFlow<Set<String>>(emptySet())
    val backgroundWatch = MutableStateFlow(true)
    val changes = MutableStateFlow<List<PermChange>>(emptyList())
    val lastCheck = MutableStateFlow(0L)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("spy", Context.MODE_PRIVATE)
        trusted.value = prefs.getStringSet("trusted", emptySet())!!.toSet()
        backgroundWatch.value = prefs.getBoolean("bg", true)
        lastCheck.value = prefs.getLong("last", 0L)
        changes.value = try {
            val arr = JSONArray(prefs.getString("changes", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val g = o.optJSONArray("g") ?: JSONArray()
                PermChange(o.optLong("t"), o.optString("p"), o.optString("l"), o.optBoolean("n"), (0 until g.length()).map { g.optString(it) })
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun setTrusted(pkg: String, trust: Boolean) {
        trusted.update { if (trust) it + pkg else it - pkg }
        prefs.edit().putStringSet("trusted", trusted.value).apply()
    }

    fun setBackgroundWatch(on: Boolean) {
        backgroundWatch.value = on
        prefs.edit().putBoolean("bg", on).apply()
    }

    fun markChecked() {
        lastCheck.value = System.currentTimeMillis()
        prefs.edit().putLong("last", lastCheck.value).apply()
    }

    fun addChanges(list: List<PermChange>) {
        if (list.isEmpty()) return
        changes.update { (list + it).take(100) }
        saveChanges()
    }

    fun clearChanges() {
        changes.value = emptyList()
        saveChanges()
    }

    private fun saveChanges() {
        val arr = JSONArray()
        changes.value.forEach { c ->
            arr.put(JSONObject().put("t", c.time).put("p", c.pkg).put("l", c.label).put("n", c.newApp).put("g", JSONArray(c.gained)))
        }
        prefs.edit().putString("changes", arr.toString()).apply()
    }

    fun raw(): SharedPreferences = prefs
}
