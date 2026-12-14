package uk.co.bedroomcodestudios.gatekeeper.vpn

import android.content.Context
import uk.co.bedroomcodestudios.gatekeeper.data.Store

object Blocklist {
    @Volatile
    private var builtIn: Set<String> = emptySet()

    fun load(context: Context) {
        if (builtIn.isNotEmpty()) return
        builtIn = try {
            context.assets.open("trackers.txt").bufferedReader().useLines { lines ->
                lines.map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .toHashSet()
            }
        } catch (e: Exception) {
            emptySet()
        }
    }

    val size: Int get() = builtIn.size

    /** Checks the domain and each parent (a.b.tracker.com -> b.tracker.com -> tracker.com). */
    fun isBlocked(domain: String): Boolean {
        val allow = Store.allowDomains.value
        val custom = Store.customBlockDomains.value
        val reported = Store.communityDomains.value
        var d = domain.lowercase().trimEnd('.')
        while (d.isNotEmpty()) {
            if (d in allow) return false
            if (d in custom || d in builtIn || d in reported) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
        return false
    }

    /** Why a domain is (or isn't) blocked, in plain English. */
    fun reason(domain: String): String {
        val allow = Store.allowDomains.value
        val custom = Store.customBlockDomains.value
        val reported = Store.communityDomains.value
        var d = domain.lowercase().trimEnd('.')
        while (d.isNotEmpty()) {
            if (d in allow) return "You chose to always allow $d"
            if (d in custom) return "You chose to always block $d"
            if (d in reported) return "Reported as a scam site by Gatekeeper users"
            if (d in builtIn) return "On Gatekeeper's built-in tracker list ($d)"
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
        }
        return "Not on any block list"
    }

    fun isReportedScam(domain: String): Boolean {
        val reported = Store.communityDomains.value
        var d = domain.lowercase().trimEnd('.')
        while (d.isNotEmpty()) {
            if (d in reported) return true
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
        }
        return false
    }
}
