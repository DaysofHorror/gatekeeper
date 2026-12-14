package uk.co.bedroomcodestudios.gatekeeper

import android.app.Application
import uk.co.bedroomcodestudios.gatekeeper.data.Store

class GatekeeperApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }
}
