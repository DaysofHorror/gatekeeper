package uk.co.bedroomcodestudios.gatekeeper.watch

enum class SourceKind { TEXT, EMAIL }

data class Source(val name: String, val kind: SourceKind)

/** The apps whose new-message notifications Gatekeeper checks. */
object Sources {
    private val known = mapOf(
        "com.samsung.android.messaging" to Source("Messages", SourceKind.TEXT),
        "com.google.android.apps.messaging" to Source("Google Messages", SourceKind.TEXT),
        "com.android.mms" to Source("Messages", SourceKind.TEXT),
        "com.whatsapp" to Source("WhatsApp", SourceKind.TEXT),
        "com.whatsapp.w4b" to Source("WhatsApp Business", SourceKind.TEXT),
        "org.telegram.messenger" to Source("Telegram", SourceKind.TEXT),
        "com.facebook.orca" to Source("Messenger", SourceKind.TEXT),
        "org.thoughtcrime.securesms" to Source("Signal", SourceKind.TEXT),
        "com.google.android.gm" to Source("Gmail", SourceKind.EMAIL),
        "com.samsung.android.email.provider" to Source("Samsung Email", SourceKind.EMAIL),
        "com.microsoft.office.outlook" to Source("Outlook", SourceKind.EMAIL),
        "com.yahoo.mobile.client.android.mail" to Source("Yahoo Mail", SourceKind.EMAIL),
    )

    fun of(packageName: String): Source? = known[packageName]
}
