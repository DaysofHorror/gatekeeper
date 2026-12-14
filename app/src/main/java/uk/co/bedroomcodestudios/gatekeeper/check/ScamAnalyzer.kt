package uk.co.bedroomcodestudios.gatekeeper.check

import uk.co.bedroomcodestudios.gatekeeper.data.PhoneNumbers
import uk.co.bedroomcodestudios.gatekeeper.data.Store

enum class Level { LOW, SUSPICIOUS, DANGER }

data class Finding(val title: String, val detail: String, val weight: Int)

data class LinkReport(val url: String, val host: String, val flags: List<String>)

data class Verdict(
    val level: Level,
    val score: Int,
    val findings: List<Finding>,
    val links: List<LinkReport>,
)

/**
 * Works entirely on the phone: nothing you check is sent anywhere.
 * Scores a message or link against the patterns used by common UK scams.
 */
object ScamAnalyzer {

    private data class Brand(
        val name: String,
        val textPatterns: List<String>,
        val hostKeywords: List<String>,
        val official: List<String>,
    )

    private val brands = listOf(
        Brand("Royal Mail", listOf("royal mail", "royalmail"), listOf("royalmail", "royal-mail"), listOf("royalmail.com", "royalmail.co.uk")),
        Brand("Evri", listOf("evri", "hermes"), listOf("evri", "hermes"), listOf("evri.com", "myhermes.co.uk")),
        Brand("DPD", listOf("dpd"), listOf("dpd"), listOf("dpd.co.uk", "dpd.com", "dpdlocal.co.uk")),
        Brand("DHL", listOf("dhl"), listOf("dhl"), listOf("dhl.com", "dhl.co.uk")),
        Brand("Parcelforce", listOf("parcelforce"), listOf("parcelforce"), listOf("parcelforce.com")),
        Brand("Yodel", listOf("yodel"), listOf("yodel"), listOf("yodel.co.uk")),
        Brand("HMRC", listOf("hmrc", "hm revenue"), listOf("hmrc"), listOf("gov.uk")),
        Brand("DVLA", listOf("dvla"), listOf("dvla"), listOf("gov.uk")),
        Brand("GOV.UK", listOf("gov.uk"), listOf("gov-uk", "govuk", "gov.uk-"), listOf("gov.uk")),
        Brand("NHS", listOf("nhs"), listOf("nhs"), listOf("nhs.uk", "nhs.net")),
        Brand("TV Licensing", listOf("tv licen"), listOf("tvlicen", "tv-licen"), listOf("tvlicensing.co.uk")),
        Brand("PayPal", listOf("paypal"), listOf("paypal"), listOf("paypal.com", "paypal.co.uk", "paypal.me")),
        Brand("Amazon", listOf("amazon"), listOf("amazon", "amaz0n"), listOf("amazon.co.uk", "amazon.com", "amazon.de", "amzn.to", "amzn.eu")),
        Brand("Apple", listOf("apple id", "icloud", "apple pay"), listOf("apple", "icloud"), listOf("apple.com", "icloud.com")),
        Brand("Microsoft", listOf("microsoft", "outlook", "office 365"), listOf("microsoft", "outlook", "office365"), listOf("microsoft.com", "live.com", "outlook.com", "office.com")),
        Brand("Netflix", listOf("netflix"), listOf("netflix"), listOf("netflix.com")),
        Brand("eBay", listOf("ebay"), listOf("ebay"), listOf("ebay.co.uk", "ebay.com")),
        Brand("WhatsApp", listOf("whatsapp"), listOf("whatsapp"), listOf("whatsapp.com", "wa.me")),
        Brand("Facebook", listOf("facebook", "meta"), listOf("facebook", "meta-"), listOf("facebook.com", "fb.com", "meta.com")),
        Brand("Instagram", listOf("instagram"), listOf("instagram"), listOf("instagram.com")),
        Brand("Barclays", listOf("barclays"), listOf("barclays"), listOf("barclays.co.uk", "barclays.com")),
        Brand("HSBC", listOf("hsbc"), listOf("hsbc"), listOf("hsbc.co.uk", "hsbc.com")),
        Brand("Lloyds", listOf("lloyds"), listOf("lloyds"), listOf("lloydsbank.com", "lloydsbank.co.uk")),
        Brand("NatWest", listOf("natwest"), listOf("natwest"), listOf("natwest.com")),
        Brand("Santander", listOf("santander"), listOf("santander"), listOf("santander.co.uk")),
        Brand("Halifax", listOf("halifax"), listOf("halifax"), listOf("halifax.co.uk")),
        Brand("Nationwide", listOf("nationwide"), listOf("nationwide"), listOf("nationwide.co.uk")),
        Brand("Monzo", listOf("monzo"), listOf("monzo"), listOf("monzo.com", "monzo.me")),
        Brand("Revolut", listOf("revolut"), listOf("revolut"), listOf("revolut.com", "revolut.me")),
        Brand("Coinbase", listOf("coinbase"), listOf("coinbase"), listOf("coinbase.com")),
    )

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd", "cutt.ly", "rb.gy", "shorturl.at",
        "tiny.cc", "rebrand.ly", "s.id", "t.ly", "buff.ly", "lnkd.in", "shorte.st", "v.gd", "qr.co",
    )

    private val riskyTlds = setOf(
        "top", "xyz", "icu", "shop", "online", "site", "live", "click", "buzz", "rest", "cyou", "sbs",
        "cfd", "bond", "vip", "monster", "quest", "support", "lol", "mom", "help", "info", "tk", "ml",
        "ga", "cf", "gq", "pw", "work", "fit", "loan", "win", "bid", "date", "review", "country",
        "stream", "download", "racing", "zip", "mov", "delivery", "services", "website", "space", "fun",
    )

    private const val TLDS =
        "com|net|org|uk|co|io|info|biz|me|app|xyz|top|icu|shop|online|site|live|click|buzz|cyou|sbs|cfd|" +
        "bond|vip|link|support|help|lol|mom|ru|cn|tk|ml|ga|cf|gq|pw|ly|gl|gd|at|id|us|eu|de|fr|es|it|nl|" +
        "ie|in|cc|tv|store|tech|fun|space|website|services|delivery|world|today|life|best|monster|quest|" +
        "rest|pro|asia|sh|to|im|gov|work|fit|loan|win|zip|mov|page|dev|ai"

    private val urlRegex = Regex(
        """(?i)(?:https?://|www\.)[^\s<>"']+|\b(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+(?:$TLDS)\b(?:/[^\s<>"']*)?"""
    )
    private val emailRegex = Regex("""(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}""")
    private val ipHostRegex = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val phoneRegex = Regex("""(?:\+44\s?|\b0)\d[\d\s-]{8,12}\d""")

    private class Rule(val title: String, val detail: String, val weight: Int, val phrases: List<String>)

    private val textRules = listOf(
        Rule(
            "Asks for a security code",
            "Banks, couriers and apps never ask you to send them a code you've been texted. Anyone who does is trying to get into your account.",
            45,
            listOf("send me the code", "send us the code", "share the code", "code you received", "code we sent", "code sent to you", "forward the code", "tell me the code", "6 digit code", "6-digit code"),
        ),
        Rule(
            "Classic \"Hi Mum\" scam",
            "Scammers pretend to be a son or daughter on a new number, then ask for money. Call the person on their old number before doing anything.",
            40,
            listOf("hi mum", "hi mom", "hi dad", "hey mum", "hey dad", "this is my new number", "new number", "lost my phone", "broke my phone", "phone is broken", "phone broke", "dropped my phone"),
        ),
        Rule(
            "Parcel or delivery fee",
            "Fake delivery texts are the most common UK scam. Real couriers don't text you asking for a small fee to redeliver.",
            30,
            listOf("redelivery", "re-delivery", "missed delivery", "unable to deliver", "could not be delivered", "couldn't be delivered", "delivery fee", "customs fee", "shipping fee", "address incomplete", "incomplete address", "update your address", "parcel is on hold", "package is on hold", "held at our depot", "reschedule your delivery"),
        ),
        Rule(
            "Account or payment scare",
            "Messages saying your account is locked or needs verifying are designed to panic you into entering your details on a fake page.",
            30,
            listOf("verify your account", "verify your identity", "confirm your details", "confirm your identity", "update your payment", "update your billing", "payment failed", "payment declined", "unusual activity", "suspicious activity", "unusual sign-in", "account has been locked", "account has been suspended", "account will be suspended", "account will be closed", "new payee", "safe account", "unauthorised transaction", "unauthorized transaction"),
        ),
        Rule(
            "Money, gift cards or crypto",
            "Requests for gift cards, crypto or a bank transfer are a hallmark of scams because the money can't be recovered.",
            35,
            listOf("gift card", "itunes card", "google play card", "steam card", "bitcoin", "crypto", "usdt", "wire transfer", "western union", "moneygram", "investment opportunity", "guaranteed return", "double your money"),
        ),
        Rule(
            "Prize, refund or rebate",
            "Unexpected winnings, tax refunds and energy rebates are common bait. HMRC never tells you about refunds by text.",
            25,
            listOf("you have won", "you've won", "you are a winner", "congratulations you", "claim your prize", "claim your reward", "claim your refund", "tax refund", "tax rebate", "energy rebate", "council tax rebate", "cost of living payment", "you are eligible", "you're eligible", "compensation", "free gift"),
        ),
        Rule(
            "Unpaid fine or bill",
            "Fake fines (parking, tolls, congestion charge, tax) push you to pay fast through a link.",
            20,
            listOf("unpaid", "outstanding balance", "outstanding payment", "overdue", "penalty", "fine of", "pcn", "parking charge", "congestion charge", "toll charge", "dart charge", "ulez", "final notice", "debt collector", "bailiff"),
        ),
        Rule(
            "Pressure to act fast",
            "Scammers create urgency so you don't stop to think. Genuine companies give you time.",
            15,
            listOf("urgent", "immediately", "within 24 hours", "within 24hrs", "within 12 hours", "today only", "last chance", "act now", "expires today", "will expire", "final reminder", "as soon as possible", "asap"),
        ),
        Rule(
            "Generic greeting",
            "Real companies usually use your name. \"Dear customer\" suggests a mass-sent message.",
            10,
            listOf("dear customer", "dear user", "dear client", "valued customer", "dear sir/madam", "dear account holder"),
        ),
    )

    /** Phone numbers written in a message, normalised (e.g. "07700900123"). */
    fun numbersIn(text: String): List<String> =
        phoneRegex.findAll(text).map { PhoneNumbers.normalise(it.value) }.distinct().toList()

    /** Website names in a message, without "www." */
    fun domainsIn(text: String): List<String> =
        extractLinks(text).map { hostOf(it).removePrefix("www.") }.filter { it.contains('.') }.distinct()

    fun analyse(input: String, sender: String? = null): Verdict {
        val text = input.trim()
        val lower = text.lowercase()
        val findings = mutableListOf<Finding>()

        // 0. Already reported by other Gatekeeper users.
        val reportedNumbers = Store.communityNumbers.value
        val reportedDomains = Store.communityDomains.value
        val senderNumber = sender?.takeIf { s -> s.count { it.isDigit() } >= 6 }?.let { PhoneNumbers.normalise(it) }
        val hitNumber = (listOfNotNull(senderNumber) + numbersIn(text)).firstOrNull { it in reportedNumbers }
        if (hitNumber != null) {
            findings += Finding(
                "Number reported by Gatekeeper users",
                "$hitNumber has been reported as a scam by other people using Gatekeeper.",
                50,
            )
        }
        val hitDomain = domainsIn(text).firstOrNull { d ->
            reportedDomains.any { r -> d == r || d.endsWith(".$r") }
        }
        if (hitDomain != null) {
            findings += Finding(
                "Website reported by Gatekeeper users",
                "$hitDomain has been reported as a scam site by other people using Gatekeeper.",
                55,
            )
        }

        // 1. Wording patterns.
        for (rule in textRules) {
            val hit = rule.phrases.firstOrNull { lower.contains(it) }
            if (hit != null) {
                findings += Finding(rule.title, rule.detail + "  (Spotted: \"$hit\")", rule.weight)
            }
        }

        // 2. Links.
        val links = extractLinks(text).map { reportLink(it) }
        links.forEach { link ->
            link.flags.forEach { flag ->
                val (title, weight) = flagInfo(flag, link.host)
                if (findings.none { it.title == title }) {
                    findings += Finding(title, describeFlag(flag, link.host), weight)
                }
            }
        }

        // 3. Claims to be a company but links elsewhere.
        if (links.isNotEmpty()) {
            val mentioned = brands.filter { brand -> brand.textPatterns.any { mentions(lower, it) } }
            for (brand in mentioned) {
                val anyOfficial = links.any { link -> isOfficial(link.host, brand) }
                if (!anyOfficial) {
                    findings += Finding(
                        "Claims to be ${brand.name}, but the link goes elsewhere",
                        "The message mentions ${brand.name}, but none of its links go to ${brand.official.joinToString(" or ")}. " +
                            "Links: ${links.joinToString(", ") { it.host }}.",
                        35,
                    )
                    break
                }
            }
        }

        // 4. Asks you to ring a number alongside a scare.
        if (phoneRegex.containsMatchIn(text) && findings.any { it.weight >= 20 } &&
            listOf("call", "ring", "phone us", "contact us on").any { lower.contains(it) }
        ) {
            findings += Finding(
                "Asks you to call a number",
                "If you're worried, call the company on the number from their official website or the back of your card, not the one in the message.",
                10,
            )
        }

        if (links.isNotEmpty() && findings.isNotEmpty()) {
            findings += Finding(
                "Contains a link",
                "Combined with the warning signs above, don't tap the link. Go to the company's app or website yourself instead.",
                5,
            )
        }

        val score = findings.sumOf { it.weight }.coerceAtMost(100)
        val level = when {
            score >= 55 -> Level.DANGER
            score >= 25 -> Level.SUSPICIOUS
            else -> Level.LOW
        }
        return Verdict(level, score, findings.sortedByDescending { it.weight }, links)
    }

    // ---------- Links ----------

    private fun extractLinks(text: String): List<String> {
        val withoutEmails = emailRegex.replace(text, " ")
        return urlRegex.findAll(withoutEmails)
            .map { it.value.trimEnd('.', ',', '!', '?', ')', ']', '"', '\'', ';', ':') }
            .filter { it.length > 3 }
            .distinctBy { it.lowercase() }
            .take(10)
            .toList()
    }

    fun hostOf(url: String): String {
        var s = url.lowercase()
        s = s.substringAfter("://", s)
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s = s.substringAfter('@') // "paypal.com@evil.site" really goes to evil.site
        s = s.substringBefore(':')
        return s.trimEnd('.')
    }

    private fun registrable(host: String): String {
        val parts = host.split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return host
        val tld = parts.last()
        val second = parts[parts.size - 2]
        val twoPart = tld.length == 2 && second in setOf("co", "org", "gov", "ac", "me", "ltd", "plc", "net", "nhs", "police", "com", "sch")
        return parts.takeLast(if (twoPart) 3 else 2).joinToString(".")
    }

    private fun isOfficial(host: String, brand: Brand): Boolean =
        brand.official.any { host == it || host.endsWith(".$it") }

    private fun mentions(lower: String, phrase: String): Boolean =
        if (phrase.length <= 4) Regex("""\b${Regex.escape(phrase)}\b""").containsMatchIn(lower)
        else lower.contains(phrase)

    private fun reportLink(url: String): LinkReport {
        val host = hostOf(url)
        val flags = mutableListOf<String>()
        val tld = host.substringAfterLast('.')

        if (host in shorteners) flags += "shortener"
        if (ipHostRegex.matches(host)) flags += "ip"
        if (host.contains("xn--")) flags += "punycode"
        if (url.lowercase().substringAfter("://", "").substringBefore('/').contains('@')) flags += "at"
        if (tld in riskyTlds) flags += "tld"
        if (url.lowercase().startsWith("http://")) flags += "http"
        val label = registrable(host).substringBefore('.')
        if (label.count { it == '-' } >= 2 || host.length > 40 || host.count { it == '.' } >= 4) flags += "messy"
        if (Regex("[a-z][0-9][a-z]").containsMatchIn(label)) flags += "lookalike"

        brands.forEach { brand ->
            if (brand.hostKeywords.any { host.contains(it) } && !isOfficial(host, brand)) {
                flags += "fake:${brand.name}"
            }
        }
        return LinkReport(url, host, flags.distinct())
    }

    private fun flagInfo(flag: String, host: String): Pair<String, Int> = when {
        flag.startsWith("fake:") -> "Fake ${flag.removePrefix("fake:")} web address" to 45
        flag == "ip" -> "Link uses a raw number address" to 30
        flag == "punycode" -> "Link uses lookalike characters" to 35
        flag == "at" -> "Link hides its real destination" to 35
        flag == "shortener" -> "Shortened link" to 15
        flag == "tld" -> "Unusual web address ending (.${host.substringAfterLast('.')})" to 20
        flag == "lookalike" -> "Web address swaps letters for numbers" to 20
        flag == "messy" -> "Long or cluttered web address" to 10
        flag == "http" -> "Link isn't secure (http)" to 5
        else -> flag to 5
    }

    private fun describeFlag(flag: String, host: String): String = when {
        flag.startsWith("fake:") -> {
            val name = flag.removePrefix("fake:")
            "$host contains \"$name\" in its name but isn't one of $name's real websites. This is a common trick to make a fake site look genuine."
        }
        flag == "ip" -> "$host is a bare number rather than a name. Genuine companies don't send links like this."
        flag == "punycode" -> "$host uses foreign characters that can look identical to normal letters, to imitate a real site."
        flag == "at" -> "Anything before an @ in a web address is ignored, so the link really goes to $host."
        flag == "shortener" -> "$host hides where the link really goes. Scammers use these to disguise fake sites."
        flag == "tld" -> "Web addresses ending in .${host.substringAfterLast('.')} are cheap to register and heavily used by scam sites."
        flag == "lookalike" -> "$host mixes numbers into a word (like amaz0n), a common way to imitate a real name."
        flag == "messy" -> "$host is long, has lots of hyphens or many parts, which scam sites often use to look official."
        flag == "http" -> "The link doesn't use a secure connection."
        else -> host
    }
}
