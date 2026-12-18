package com.bridge.personal.wear.ble

/**
 * Local 4-6 digit OTP / 2FA code extractor.
 * Requires contextual keywords (code, код, verification, пароль, otp, pin)
 * and avoids false positives on currency amounts, dates, and phone numbers.
 */
object OtpCodeParser {
    private val contextRegex = Regex(
        """(?<!\p{L})(code|код|otp|verification|подтверждения|пароль|pin|пин)(?!\p{L})""",
        RegexOption.IGNORE_CASE
    )
    private val codeRegex = Regex("""(?<![\d.,+\-])(\d{4,6})(?![\d.,\-])""")
    private val currencyAfterRegex = Regex("""^\s*(₽|руб|р\.|usd|eur|\$|€)""", RegexOption.IGNORE_CASE)

    fun extractOtp(title: String, message: String): String? {
        val combined = "$title $message"
        if (!contextRegex.containsMatchIn(combined)) return null
        for (match in codeRegex.findAll(combined)) {
            val code = match.groupValues[1]
            val after = combined.substring(match.range.last + 1)
            if (currencyAfterRegex.containsMatchIn(after)) continue
            if (code.length == 4 && (code.startsWith("19") || code.startsWith("20"))) {
                // Skip likely calendar years unless explicitly preceded by "код"/"code"
                val before = combined.substring(0, match.range.first)
                if (!before.contains(contextRegex)) continue
            }
            return code
        }
        return null
    }
}
