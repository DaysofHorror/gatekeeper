package uk.co.bedroomcodestudios.gatekeeper.vpn

/** Plain-English explanation of who runs a server and what it's for. */
data class TrackerDetails(
    val company: String,
    val category: Category,
    val whatItDoes: String,
    val matchedDomain: String,
)

enum class Category(val label: String, val tracker: Boolean) {
    ADVERTISING("Advertising", true),
    ANALYTICS("Analytics", true),
    ATTRIBUTION("Ad attribution", true),
    SESSION_RECORDING("Session recording", true),
    DATA_BROKER("Data broker", true),
    SOCIAL("Social tracking", true),
    CRASH("Crash reporting", true),
    DEVICE_MAKER("Phone-maker tracking", true),
    SCAM("Reported scam site", true),
    SERVICE("App service", false),
    CONTENT("Content delivery", false),
}

/**
 * Gatekeeper's built-in guide to the servers apps contact. Matches a domain and its parents,
 * so "aes.eu-south-ono-axp.amazon-adsystem.com" is explained by the "amazon-adsystem.com" entry.
 */
object TrackerInfo {

    private fun e(company: String, category: Category, what: String) = Triple(company, category, what)

    private val guide: Map<String, Triple<String, Category, String>> = mapOf(
        // ---------- Google ----------
        "doubleclick.net" to e("Google", Category.ADVERTISING,
            "Google's main ad-serving and ad-tracking network. It decides which ad to show you, records that you saw or clicked it, and links that to your interests across millions of apps and websites."),
        "googleadservices.com" to e("Google", Category.ADVERTISING,
            "Google Ads conversion tracking. It tells advertisers when someone who saw their ad later bought something or installed an app."),
        "googlesyndication.com" to e("Google", Category.ADVERTISING,
            "Google AdSense / AdMob delivery. It loads the banner and video ads shown inside apps and on websites."),
        "adservice.google.com" to e("Google", Category.ADVERTISING,
            "Google's ad service used to personalise ads and sync tracking IDs between ad companies."),
        "admob.com" to e("Google", Category.ADVERTISING,
            "AdMob, Google's in-app ad network. Very common in free games and apps."),
        "imasdk.googleapis.com" to e("Google", Category.ADVERTISING,
            "Google's video-ad kit, used to play pre-roll and in-app video adverts."),
        "app-measurement.com" to e("Google (Firebase)", Category.ANALYTICS,
            "Firebase / Google Analytics for apps. It records which screens you open, how long you stay and what you tap, and shares this with Google's ad systems if the developer links them."),
        "google-analytics.com" to e("Google", Category.ANALYTICS,
            "Google Analytics. It records your visits, clicks and time spent so the site or app owner (and Google) can measure behaviour."),
        "analytics.google.com" to e("Google", Category.ANALYTICS,
            "Google Analytics data collection."),
        "googletagmanager.com" to e("Google", Category.ANALYTICS,
            "Google Tag Manager. A container that loads other tracking scripts (analytics, ad pixels) into a page or app."),
        "googletagservices.com" to e("Google", Category.ADVERTISING,
            "Google's ad tag library, used to request and display ads."),
        "crashlytics.com" to e("Google (Firebase)", Category.CRASH,
            "Firebase Crashlytics. It sends crash reports and device details to the app's developer. Blocking it is harmless to you."),
        "googleapis.com" to e("Google", Category.SERVICE,
            "Google's general service servers (maps, sign-in, fonts, Play services and more). Usually needed for apps to work."),
        "gstatic.com" to e("Google", Category.CONTENT,
            "Google's static content servers (images, scripts, fonts). Usually needed."),
        "googlevideo.com" to e("Google (YouTube)", Category.CONTENT,
            "YouTube's video servers. These deliver the actual videos."),
        "youtube.com" to e("Google (YouTube)", Category.SERVICE, "YouTube's main service."),

        // ---------- Amazon ----------
        "amazon-adsystem.com" to e("Amazon Ads", Category.ADVERTISING,
            "Amazon's advertising network. Servers like \"aax\" and \"aes\" are Amazon's ad exchange: they run a split-second auction to choose which ad you see, then record that you saw it. Amazon can use what you browse and buy on Amazon to target these ads. The \"eu\" part of the name just means a European server."),
        "assoc-amazon.com" to e("Amazon", Category.ADVERTISING,
            "Amazon Associates affiliate tracking. It records when you click a product link that earns someone commission."),
        "cloudfront.net" to e("Amazon Web Services", Category.CONTENT,
            "Amazon CloudFront, a content delivery network used by thousands of apps for images and files. Usually needed, though some trackers hide behind it too."),
        "amazonaws.com" to e("Amazon Web Services", Category.SERVICE,
            "Amazon's cloud servers, used by many apps to run their back end. Usually needed."),

        // ---------- Meta ----------
        "an.facebook.com" to e("Meta (Facebook)", Category.ADVERTISING,
            "Meta Audience Network. It shows Facebook-targeted ads inside other companies' apps and reports back to Meta."),
        "connect.facebook.net" to e("Meta (Facebook)", Category.SOCIAL,
            "The Facebook Pixel and SDK. It tells Meta what you do on other websites and apps (pages viewed, purchases, sign-ups) even if you don't use Facebook at that moment."),
        "pixel.facebook.com" to e("Meta (Facebook)", Category.SOCIAL,
            "Meta's tracking pixel. Records events from other sites and apps for ad targeting."),
        "graph.facebook.com" to e("Meta (Facebook)", Category.SOCIAL,
            "Facebook's data API. Used for \"Log in with Facebook\" but also by the Facebook SDK inside other apps to send usage events to Meta."),
        "facebook.com" to e("Meta (Facebook)", Category.SERVICE, "Facebook's main service."),
        "fbcdn.net" to e("Meta (Facebook)", Category.CONTENT, "Facebook and Instagram's image and video servers."),
        "instagram.com" to e("Meta (Instagram)", Category.SERVICE, "Instagram's main service."),
        "cdninstagram.com" to e("Meta (Instagram)", Category.CONTENT, "Instagram's photo and video servers."),
        "whatsapp.net" to e("Meta (WhatsApp)", Category.SERVICE, "WhatsApp's messaging servers."),

        // ---------- TikTok / ByteDance ----------
        "analytics.tiktok.com" to e("TikTok (ByteDance)", Category.SOCIAL,
            "The TikTok Pixel. It tells TikTok what you do on other websites and apps so it can target ads."),
        "ads.tiktok.com" to e("TikTok (ByteDance)", Category.ADVERTISING, "TikTok's ad platform."),
        "business-api.tiktok.com" to e("TikTok (ByteDance)", Category.SOCIAL,
            "TikTok's Events API, which lets businesses send your activity to TikTok from their servers."),
        "pangle.io" to e("Pangle (ByteDance)", Category.ADVERTISING,
            "Pangle, TikTok owner ByteDance's in-app ad network, common in mobile games."),
        "pangleglobal.com" to e("Pangle (ByteDance)", Category.ADVERTISING, "Pangle ad network (ByteDance)."),

        // ---------- Microsoft / X / LinkedIn ----------
        "bat.bing.com" to e("Microsoft Advertising", Category.ADVERTISING,
            "Bing Ads Universal Event Tracking. Records what you do on a site so Microsoft can target and measure ads."),
        "clarity.ms" to e("Microsoft Clarity", Category.SESSION_RECORDING,
            "Microsoft Clarity records your taps, scrolls and mouse movements and replays them for the site owner, like a video of your visit."),
        "ads.linkedin.com" to e("LinkedIn (Microsoft)", Category.ADVERTISING, "LinkedIn's ad tracking (Insight Tag)."),
        "analytics.twitter.com" to e("X (Twitter)", Category.ADVERTISING, "X / Twitter's conversion tracking pixel."),
        "ads-twitter.com" to e("X (Twitter)", Category.ADVERTISING, "X / Twitter's ad tracking scripts."),

        // ---------- Attribution & analytics SDKs ----------
        "adjust.com" to e("Adjust (AppLovin)", Category.ATTRIBUTION,
            "Adjust works out which advert made you install or open an app, and tracks what you do afterwards (purchases, levels reached) to report back to advertisers."),
        "adjust.io" to e("Adjust (AppLovin)", Category.ATTRIBUTION, "Adjust install and event tracking."),
        "appsflyer.com" to e("AppsFlyer", Category.ATTRIBUTION,
            "AppsFlyer is one of the biggest app-tracking companies. It links your installs, purchases and in-app actions back to the ads you saw, across many apps."),
        "appsflyersdk.com" to e("AppsFlyer", Category.ATTRIBUTION, "AppsFlyer's tracking SDK servers."),
        "branch.io" to e("Branch", Category.ATTRIBUTION,
            "Branch handles smart links that open apps, and tracks which link or ad led you there."),
        "app.link" to e("Branch", Category.ATTRIBUTION, "Branch deep-link and tracking domain."),
        "kochava.com" to e("Kochava", Category.ATTRIBUTION,
            "Kochava is an attribution and data company. It has faced legal action in the US over selling location data."),
        "singular.net" to e("Singular", Category.ATTRIBUTION, "Singular, ad attribution and marketing analytics."),
        "mixpanel.com" to e("Mixpanel", Category.ANALYTICS, "Mixpanel product analytics. It records each tap and screen in detail for the app's makers."),
        "amplitude.com" to e("Amplitude", Category.ANALYTICS, "Amplitude product analytics. It tracks how you use an app, step by step."),
        "segment.io" to e("Segment (Twilio)", Category.ANALYTICS, "Segment collects your app activity and forwards it to many other analytics and ad tools at once."),
        "segment.com" to e("Segment (Twilio)", Category.ANALYTICS, "Segment data collection."),
        "flurry.com" to e("Flurry (Yahoo)", Category.ANALYTICS, "Flurry analytics, owned by Yahoo. Tracks app usage and feeds Yahoo's ad network."),
        "braze.com" to e("Braze", Category.ANALYTICS, "Braze marketing analytics. It tracks your behaviour to send targeted notifications and emails."),
        "appboy.com" to e("Braze", Category.ANALYTICS, "Braze (formerly Appboy) marketing tracking."),
        "hotjar.com" to e("Hotjar", Category.SESSION_RECORDING, "Hotjar records where you tap and scroll, and can replay your visit for the site owner."),
        "fullstory.com" to e("FullStory", Category.SESSION_RECORDING, "FullStory records and replays your entire session for the app or site owner."),
        "smartlook.com" to e("Smartlook", Category.SESSION_RECORDING, "Smartlook records your screen activity inside apps."),
        "uxcam.com" to e("UXCam", Category.SESSION_RECORDING, "UXCam records your screen and taps inside apps."),
        "newrelic.com" to e("New Relic", Category.ANALYTICS, "New Relic performance monitoring. Mostly technical data about the app's speed."),
        "bugsnag.com" to e("Bugsnag", Category.CRASH, "Bugsnag crash reporting for developers."),
        "sentry.io" to e("Sentry", Category.CRASH, "Sentry error and crash reporting for developers."),
        "onesignal.com" to e("OneSignal", Category.SERVICE, "OneSignal push notifications. It sends the app's notifications, so blocking may stop them."),

        // ---------- Ad networks ----------
        "applovin.com" to e("AppLovin", Category.ADVERTISING, "AppLovin, one of the largest in-game ad networks. It shows video and play-able ads in free games."),
        "applvn.com" to e("AppLovin", Category.ADVERTISING, "AppLovin ad delivery."),
        "unityads.unity3d.com" to e("Unity Ads", Category.ADVERTISING, "Unity's in-game ad network, used by many mobile games."),
        "ironsrc.com" to e("ironSource (Unity)", Category.ADVERTISING, "ironSource in-game ads and app promotion."),
        "ironsrc.mobi" to e("ironSource (Unity)", Category.ADVERTISING, "ironSource ad delivery."),
        "vungle.com" to e("Liftoff Vungle", Category.ADVERTISING, "Vungle in-app video ads."),
        "liftoff.io" to e("Liftoff", Category.ADVERTISING, "Liftoff app-install advertising."),
        "chartboost.com" to e("Chartboost", Category.ADVERTISING, "Chartboost in-game ads."),
        "inmobi.com" to e("InMobi", Category.ADVERTISING, "InMobi mobile ads and data."),
        "mintegral.com" to e("Mintegral", Category.ADVERTISING, "Mintegral in-app ads."),
        "moloco.com" to e("Moloco", Category.ADVERTISING, "Moloco machine-learning ad buying."),
        "taboola.com" to e("Taboola", Category.ADVERTISING, "Taboola \"recommended stories\" ad widgets on news sites."),
        "outbrain.com" to e("Outbrain", Category.ADVERTISING, "Outbrain \"you may also like\" sponsored links."),
        "criteo.com" to e("Criteo", Category.ADVERTISING, "Criteo re-targeting. The reason products you looked at follow you around the internet."),
        "criteo.net" to e("Criteo", Category.ADVERTISING, "Criteo re-targeting ads."),
        "adnxs.com" to e("Xandr (Microsoft)", Category.ADVERTISING, "Xandr / AppNexus ad exchange, which auctions ad space in real time."),
        "rubiconproject.com" to e("Magnite", Category.ADVERTISING, "Magnite (Rubicon Project) ad exchange."),
        "pubmatic.com" to e("PubMatic", Category.ADVERTISING, "PubMatic ad exchange."),
        "openx.net" to e("OpenX", Category.ADVERTISING, "OpenX ad exchange."),
        "casalemedia.com" to e("Index Exchange", Category.ADVERTISING, "Index Exchange ad auctions."),
        "adsrvr.org" to e("The Trade Desk", Category.ADVERTISING, "The Trade Desk, which buys ads on behalf of brands and builds profiles to target them."),
        "moatads.com" to e("Moat (Oracle)", Category.ADVERTISING, "Moat ad-viewing measurement: checks whether you actually saw an ad."),
        "scorecardresearch.com" to e("Comscore", Category.ANALYTICS, "Comscore audience measurement. Tracks which sites and apps you use for market research."),
        "quantserve.com" to e("Quantcast", Category.DATA_BROKER, "Quantcast audience profiling and ad targeting."),
        "demdex.net" to e("Adobe", Category.DATA_BROKER, "Adobe Audience Manager. It builds a profile of you that brands use to target ads."),
        "omtrdc.net" to e("Adobe", Category.ANALYTICS, "Adobe Analytics data collection."),
        "bluekai.com" to e("Oracle", Category.DATA_BROKER, "Oracle BlueKai, one of the largest data brokers. It combines your browsing data into a sellable profile."),
        "rlcdn.com" to e("LiveRamp", Category.DATA_BROKER, "LiveRamp links your identity across devices, emails and shops for advertisers."),
        "tapad.com" to e("Tapad (Experian)", Category.DATA_BROKER, "Tapad cross-device tracking: works out that your phone, laptop and TV belong to the same person."),
        "crwdcntrl.net" to e("Lotame", Category.DATA_BROKER, "Lotame audience data platform."),
        "krxd.net" to e("Salesforce", Category.DATA_BROKER, "Salesforce Audience Studio (Krux) data collection."),

        // ---------- Phone makers ----------
        "samsungads.com" to e("Samsung", Category.DEVICE_MAKER, "Samsung Ads. Samsung's own advertising platform, used on its phones and smart TVs."),
        "samsungadhub.com" to e("Samsung", Category.DEVICE_MAKER, "Samsung's ad hub for showing and measuring ads."),
        "samsungknox.com" to e("Samsung", Category.DEVICE_MAKER, "Samsung Knox analytics. Usage data sent to Samsung."),
        "samsung.com" to e("Samsung", Category.SERVICE, "Samsung's services (account, updates, apps). Usually needed."),
        "samsungcloud.com" to e("Samsung", Category.SERVICE, "Samsung Cloud backup and sync."),
        "xiaomi.com" to e("Xiaomi", Category.DEVICE_MAKER, "Xiaomi services and ads."),
        "hicloud.com" to e("Huawei", Category.DEVICE_MAKER, "Huawei cloud and analytics."),

        // ---------- Common services ----------
        "akamaihd.net" to e("Akamai", Category.CONTENT, "Akamai content delivery, used by many big companies. Usually needed."),
        "akamaized.net" to e("Akamai", Category.CONTENT, "Akamai content delivery."),
        "cloudflare.com" to e("Cloudflare", Category.SERVICE, "Cloudflare network services."),
        "apple.com" to e("Apple", Category.SERVICE, "Apple services."),
        "microsoft.com" to e("Microsoft", Category.SERVICE, "Microsoft services."),
        "spotify.com" to e("Spotify", Category.SERVICE, "Spotify's service."),
        "netflix.com" to e("Netflix", Category.SERVICE, "Netflix's service."),
    )

    fun lookup(domain: String, reportedScam: Boolean): TrackerDetails? {
        if (reportedScam) {
            return TrackerDetails(
                "Unknown (reported scam)", Category.SCAM,
                "Other Gatekeeper users have reported this website as a scam, so it's blocked to stop you landing on it by accident.",
                domain,
            )
        }
        var d = domain.lowercase().trimEnd('.')
        while (d.isNotEmpty()) {
            guide[d]?.let { (company, category, what) -> return TrackerDetails(company, category, what, d) }
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
        }
        return null
    }

    /** A description of what a company does, taken from its main tracking entry. */
    fun describeCompany(company: String): Pair<Category, String>? {
        val entries = guide.values.filter { it.first == company }
        val best = entries.firstOrNull { it.second.tracker } ?: entries.firstOrNull() ?: return null
        return best.second to best.third
    }

    /** "aes.eu-south-ono-axp.amazon-adsystem.com" -> "amazon-adsystem.com" */
    fun baseDomain(domain: String): String {
        val parts = domain.lowercase().trimEnd('.').split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return parts.joinToString(".")
        val tld = parts.last()
        val second = parts[parts.size - 2]
        val twoPart = tld.length == 2 && second in setOf("co", "org", "gov", "ac", "me", "ltd", "plc", "net", "com")
        return parts.takeLast(if (twoPart) 3 else 2).joinToString(".")
    }

    /** A rough guess from the name itself when the domain isn't in the guide. */
    fun guessFromName(domain: String): String? {
        val d = domain.lowercase()
        return when {
            listOf("ads", "adserver", "adsystem", "adservice", "advert", "doubleclick", "banner").any { d.contains(it) } ->
                "The name suggests this server delivers or tracks adverts."
            listOf("analytics", "metrics", "telemetry", "stats", "measure", "collect", "beacon", "log.", "events").any { d.contains(it) } ->
                "The name suggests this server collects usage statistics about what you do."
            listOf("track", "pixel", "tag.", "attribution").any { d.contains(it) } ->
                "The name suggests this is a tracking server."
            listOf("cdn", "static", "img", "media", "video", "content").any { d.contains(it) } ->
                "The name suggests this server delivers images, video or files, which is usually needed for the app to work."
            listOf("api", "auth", "login", "account").any { d.contains(it) } ->
                "The name suggests this is part of the app's own service, which is usually needed."
            else -> null
        }
    }
}
