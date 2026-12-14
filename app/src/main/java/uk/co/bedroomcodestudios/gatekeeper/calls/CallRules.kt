package uk.co.bedroomcodestudios.gatekeeper.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import uk.co.bedroomcodestudios.gatekeeper.data.PhoneNumbers
import uk.co.bedroomcodestudios.gatekeeper.data.Store

data class CallDecision(val block: Boolean, val reason: String)

object CallRules {

    /** UK number ranges that are rarely used by genuine callers but often by scammers. */
    private val suspiciousPrefixes = listOf(
        "070" to "Personal-number range (070) often used by scammers",
        "0871" to "Premium-rate range (0871)",
        "0872" to "Premium-rate range (0872)",
        "0873" to "Premium-rate range (0873)",
        "09" to "Premium-rate range (09)",
    )

    fun evaluate(context: Context, rawNumber: String?, withheld: Boolean): CallDecision {
        val settings = Store.callSettings.value

        if (withheld || rawNumber.isNullOrBlank()) {
            return if (settings.blockWithheld) CallDecision(true, "Withheld number")
            else CallDecision(false, "Withheld number (allowed)")
        }

        val number = PhoneNumbers.normalise(rawNumber)

        Store.blockList.value.firstOrNull { PhoneNumbers.normalise(it.number) == number }?.let {
            val who = if (it.label.isNotBlank()) " (${it.label})" else ""
            return CallDecision(true, "On your block list$who")
        }

        val contact = isContact(context, rawNumber)
        if (contact) return CallDecision(false, "In your contacts")

        if (settings.blockCommunityNumbers && number in Store.communityNumbers.value) {
            return CallDecision(true, "Reported as a scam by Gatekeeper users")
        }

        if (settings.blockSuspiciousRanges) {
            suspiciousPrefixes.firstOrNull { number.startsWith(it.first) }?.let {
                return CallDecision(true, it.second)
            }
        }

        if (settings.blockInternational && PhoneNumbers.isInternational(rawNumber)) {
            return CallDecision(true, "International number")
        }

        if (settings.blockNonContacts) {
            return CallDecision(true, "Not in your contacts")
        }

        return CallDecision(false, "No warning signs")
    }

    private fun isContact(context: Context, number: String): Boolean {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)
                ?.use { it.count > 0 } ?: false
        } catch (e: Exception) {
            false
        }
    }
}
