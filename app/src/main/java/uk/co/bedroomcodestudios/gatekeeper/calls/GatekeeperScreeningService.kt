package uk.co.bedroomcodestudios.gatekeeper.calls

import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import uk.co.bedroomcodestudios.gatekeeper.data.CallEvent
import uk.co.bedroomcodestudios.gatekeeper.data.Store

/**
 * Android hands every incoming call from a number that isn't in your contacts to this service
 * (once Gatekeeper is set as the caller ID & spam app). We decide in milliseconds whether to let it ring.
 */
class GatekeeperScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(callDetails, CallScreeningService.CallResponse.Builder().build())
            return
        }

        val raw = callDetails.handle?.schemeSpecificPart
        val withheld = callDetails.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
        val decision = try {
            CallRules.evaluate(this, raw, withheld)
        } catch (e: Exception) {
            CallDecision(false, "Check failed")
        }

        val response = if (decision.block) {
            CallScreeningService.CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipCallLog(false)
                .setSkipNotification(true)
                .build()
        } else {
            CallScreeningService.CallResponse.Builder().build()
        }
        respondToCall(callDetails, response)

        Store.logCall(
            CallEvent(
                time = System.currentTimeMillis(),
                number = if (raw.isNullOrBlank() || withheld) "Withheld" else raw,
                blocked = decision.block,
                reason = decision.reason,
            )
        )
    }
}
