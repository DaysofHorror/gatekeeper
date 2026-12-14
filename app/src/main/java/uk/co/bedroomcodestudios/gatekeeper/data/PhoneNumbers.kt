package uk.co.bedroomcodestudios.gatekeeper.data

object PhoneNumbers {
    /** Turns "+44 7700 900123", "0044..." and "07700-900123" into the same form: "07700900123". */
    fun normalise(raw: String): String {
        var n = raw.filter { it.isDigit() || it == '+' }
        if (n.startsWith("00")) n = "+" + n.substring(2)
        if (n.startsWith("+44")) n = "0" + n.substring(3)
        return n
    }

    fun isInternational(raw: String): Boolean {
        val n = normalise(raw)
        return n.startsWith("+")
    }
}
