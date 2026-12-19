package uk.co.bedroomcodestudios.gatekeeper

import android.app.Application
import uk.co.bedroomcodestudios.gatekeeper.data.Stats
import uk.co.bedroomcodestudios.gatekeeper.data.Store
import uk.co.bedroomcodestudios.gatekeeper.watch.Alerts
import uk.co.bedroomcodestudios.gatekeeper.wifi.DeviceWatch
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyStore
import uk.co.bedroomcodestudios.gatekeeper.spy.SpyWatch
import uk.co.bedroomcodestudios.gatekeeper.xray.SdkScanner
import uk.co.bedroomcodestudios.gatekeeper.xray.TrackerLog

class GatekeeperApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Stats.init(this)
        TrackerLog.init(this)
        SpyStore.init(this)
        SdkScanner.init(this)
        Stats.onWeeklyReportDue = { ctx -> Alerts.showWeeklyReport(ctx) }
        DeviceWatch.ensureScheduled(this)
        SpyWatch.ensureScheduled(this)
        uk.co.bedroomcodestudios.gatekeeper.vpn.ThreatLists.ensureLoaded(this)
        uk.co.bedroomcodestudios.gatekeeper.vpn.ThreatLists.ensureScheduled(this)
    }
}
