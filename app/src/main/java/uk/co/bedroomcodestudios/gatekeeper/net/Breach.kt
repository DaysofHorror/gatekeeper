package uk.co.bedroomcodestudios.gatekeeper.net

import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Checks a password against Have I Been Pwned's Pwned Passwords list using "k-anonymity":
 * only the first 5 characters of the password's SHA-1 fingerprint leave the phone, never the
 * password itself. The match is done here on the phone.
 */
object Breach {
    /** Returns how many times the password appears in known breaches (0 = not found), or -1 on error. */
    fun timesPwned(password: String): Int {
        return try {
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest(password.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02X".format(it) }
            val prefix = sha1.substring(0, 5)
            val suffix = sha1.substring(5)
            val conn = (URL("https://api.pwnedpasswords.com/range/$prefix").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Add-Padding", "true")
                setRequestProperty("User-Agent", "Gatekeeper-Android")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            body.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.substringBefore(':').equals(suffix, ignoreCase = true) }
                ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            -1
        }
    }
}
