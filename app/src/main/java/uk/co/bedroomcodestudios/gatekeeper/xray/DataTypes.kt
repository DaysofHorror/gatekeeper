package uk.co.bedroomcodestudios.gatekeeper.xray

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.ui.graphics.vector.ImageVector
import uk.co.bedroomcodestudios.gatekeeper.vpn.Category

enum class Risk(val label: String) { LOW("Low"), MEDIUM("Medium"), HIGH("High") }

/** The kinds of information tracking companies typically gather. */
enum class DataType(val label: String, val detail: String, val risk: Risk, val icon: ImageVector) {
    AD_ID("Advertising ID", "A code that follows you between apps, so companies can join up what you do in each one.", Risk.HIGH, Icons.Outlined.Fingerprint),
    DEVICE("Phone details", "Model, Android version, language, screen size, battery and network type.", Risk.LOW, Icons.Outlined.PhoneAndroid),
    IP("IP address", "Your internet address, which gives away your rough location (town or area).", Risk.MEDIUM, Icons.Outlined.Public),
    LOCATION("Location", "Where you are, sometimes precisely, and where you go over time.", Risk.HIGH, Icons.Outlined.LocationOn),
    IN_APP("What you do in the app", "Screens you open, buttons you tap, how long you stay, what you search for.", Risk.MEDIUM, Icons.Outlined.TouchApp),
    SCREEN("Screen recordings", "A replay of your screen and taps inside the app, as if someone watched over your shoulder.", Risk.HIGH, Icons.Outlined.Videocam),
    INTERESTS("Interests profile", "Guesses about your hobbies, income, health and life events, built up over time for ad targeting.", Risk.HIGH, Icons.Outlined.Favorite),
    PURCHASES("Purchases & sign-ups", "What you buy, subscribe to or sign up for, and how much you spend.", Risk.MEDIUM, Icons.Outlined.ShoppingCart),
    ADS_SEEN("Ads you saw & clicked", "Which ads you were shown, which you tapped, and whether you installed or bought afterwards.", Risk.MEDIUM, Icons.Outlined.Campaign),
    IDENTITY("Linked to you", "Matched to your account, email or phone number, so it's tied to you by name.", Risk.HIGH, Icons.Outlined.Person),
    OTHER_APPS("Other apps you use", "Which other apps are installed or used on your phone.", Risk.HIGH, Icons.Outlined.Apps),
    CRASHES("Crash reports", "What the app was doing when it crashed. Mostly harmless and helps fix bugs.", Risk.LOW, Icons.Outlined.BugReport),
}

/**
 * What each kind of tracker typically collects, based on the companies' own documentation
 * and privacy policies. These are the usual data types, not a record of what was sent:
 * Gatekeeper blocks trackers before anything is sent.
 */
object DataTypes {
    private val byCategory: Map<Category, List<DataType>> = mapOf(
        Category.ADVERTISING to listOf(DataType.AD_ID, DataType.INTERESTS, DataType.ADS_SEEN, DataType.IP, DataType.DEVICE),
        Category.ANALYTICS to listOf(DataType.IN_APP, DataType.AD_ID, DataType.DEVICE, DataType.IP),
        Category.ATTRIBUTION to listOf(DataType.AD_ID, DataType.ADS_SEEN, DataType.PURCHASES, DataType.IP, DataType.DEVICE),
        Category.SESSION_RECORDING to listOf(DataType.SCREEN, DataType.IN_APP, DataType.DEVICE, DataType.IP),
        Category.DATA_BROKER to listOf(DataType.IDENTITY, DataType.INTERESTS, DataType.LOCATION, DataType.AD_ID, DataType.PURCHASES),
        Category.SOCIAL to listOf(DataType.IDENTITY, DataType.IN_APP, DataType.PURCHASES, DataType.AD_ID, DataType.DEVICE),
        Category.CRASH to listOf(DataType.CRASHES, DataType.DEVICE),
        Category.DEVICE_MAKER to listOf(DataType.DEVICE, DataType.OTHER_APPS, DataType.AD_ID, DataType.IP),
        Category.SCAM to emptyList(),
        Category.SERVICE to emptyList(),
        Category.CONTENT to emptyList(),
    )

    /** Companies known to collect more than their category suggests. */
    private val extra: Map<String, List<DataType>> = mapOf(
        "Meta" to listOf(DataType.IDENTITY, DataType.PURCHASES, DataType.IN_APP, DataType.INTERESTS),
        "Google" to listOf(DataType.IDENTITY, DataType.INTERESTS, DataType.LOCATION),
        "TikTok" to listOf(DataType.IDENTITY, DataType.IN_APP, DataType.INTERESTS),
        "Pangle" to listOf(DataType.INTERESTS, DataType.IN_APP),
        "Amazon" to listOf(DataType.PURCHASES, DataType.INTERESTS),
        "X" to listOf(DataType.IDENTITY),
        "LinkedIn" to listOf(DataType.IDENTITY),
        "Microsoft" to listOf(DataType.IDENTITY),
        "Oracle" to listOf(DataType.IDENTITY, DataType.INTERESTS, DataType.PURCHASES),
        "LiveRamp" to listOf(DataType.IDENTITY),
        "Tapad" to listOf(DataType.IDENTITY),
        "Samsung" to listOf(DataType.OTHER_APPS),
        "Xiaomi" to listOf(DataType.OTHER_APPS),
        "Huawei" to listOf(DataType.OTHER_APPS),
        "Unity" to listOf(DataType.IN_APP),
        "AppLovin" to listOf(DataType.OTHER_APPS),
        "ironSource" to listOf(DataType.OTHER_APPS),
        "Foursquare" to listOf(DataType.LOCATION),
        "Cuebiq" to listOf(DataType.LOCATION),
        "Radar" to listOf(DataType.LOCATION),
        "Huq" to listOf(DataType.LOCATION),
        "Tutela" to listOf(DataType.LOCATION, DataType.DEVICE),
        "OneSignal" to listOf(DataType.LOCATION),
        "FullStory" to listOf(DataType.SCREEN),
        "UXCam" to listOf(DataType.SCREEN),
        "Smartlook" to listOf(DataType.SCREEN),
        "Hotjar" to listOf(DataType.SCREEN),
    )

    fun forCompany(company: String?, category: Category?): List<DataType> {
        val base = category?.let { byCategory[it] } ?: emptyList()
        val more = company?.let { extra[it] } ?: emptyList()
        return (base + more).distinct().sortedBy { -it.risk.ordinal }
    }

    fun union(lists: Collection<List<DataType>>): List<DataType> =
        lists.flatten().distinct().sortedBy { -it.risk.ordinal }

    fun riskOf(types: List<DataType>): Risk = types.maxByOrNull { it.risk.ordinal }?.risk ?: Risk.LOW
}
