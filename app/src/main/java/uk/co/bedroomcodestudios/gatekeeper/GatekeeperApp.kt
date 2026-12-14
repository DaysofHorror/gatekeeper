package uk.co.bedroomcodestudios.gatekeeper

import android.app.Application
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.watch.Alerts
import uk.co.bedroomcodestudios.gatekeeper.wifi.DeviceWatch

class GatekeeperApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Stats.init(this)
        Stats.onWeeklyReportDue = { ctx -> Alerts.showWeeklyReport(ctx) }
        DeviceWatch.ensureScheduled(this)
    }
}
