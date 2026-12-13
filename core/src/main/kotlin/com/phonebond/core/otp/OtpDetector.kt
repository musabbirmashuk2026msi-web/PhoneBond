package com.phonebond.core.otp

private val DEFAULT_NUMERIC_CODE = Regex("(?<![A-Za-z0-9#₹$€£৳])(\\d{4,8})(?![A-Za-z0-9])")
private val DEFAULT_ALPHANUMERIC_CODE = Regex("\\b([A-Z]{1,3}-\\d{4,6})\\b", RegexOption.IGNORE_CASE)
private val CURRENCY_AMOUNT = Regex("(?i)(usd|bdt|tk\\.?|inr|eur|gbp|\\$|€|£|₹|৳)\\s*\\d[\\d,.]*")

val DEFAULT_KEYWORDS: Set<String> = setOf(
    "otp", "one-time", "one time", "verification code", "verify", "passcode",
    "security code", "auth code", "login code", "sign-in code", "2fa", "mfa",
    "confirmation code", "use code", "your code", "pin is", "code is", "valid for", "do not share"
)

data class OtpDetectionConfig(
    val enabled: Boolean = true,
    val customKeywords: Set<String> = DEFAULT_KEYWORDS,
    val customRegexPattern: String? = null
)

data class OtpMatchResult(
    val isOtp: Boolean,
    val code: String? = null,
    val confidence: Float = 0f,
    val matchedKeywords: Int = 0
)

object OtpDetector {
    fun detect(title: String, body: String, config: OtpDetectionConfig): OtpMatchResult {
        if (!config.enabled) return OtpMatchResult(isOtp = false)

        val source = "$title\n$body"
        val matchedKeywords = config.customKeywords
            .asSequence()
            .filter { it.isNotBlank() }
            .count { keyword -> source.contains(keyword, ignoreCase = true) }
        if (matchedKeywords == 0) return OtpMatchResult(isOtp = false)

        val scrubbed = CURRENCY_AMOUNT.replace(source, " [AMOUNT] ")
        val configuredPattern = config.customRegexPattern
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

        val match = if (configuredPattern != null) {
            configuredPattern.find(scrubbed)
        } else {
            DEFAULT_NUMERIC_CODE.find(scrubbed) ?: DEFAULT_ALPHANUMERIC_CODE.find(scrubbed)
        } ?: return OtpMatchResult(isOtp = false, matchedKeywords = matchedKeywords)

        val extracted = match.groups[1]?.value ?: match.value
        if (extracted.length == 4 && extracted.all(Char::isDigit)) {
            val year = extracted.toIntOrNull()
            if (year != null && year in 1900..2099 && matchedKeywords < 2) {
                return OtpMatchResult(isOtp = false, matchedKeywords = matchedKeywords)
            }
        }

        val confidence = (0.55f + minOf(3, matchedKeywords) * 0.15f).coerceAtMost(0.99f)
        return OtpMatchResult(isOtp = true, code = extracted, confidence = confidence, matchedKeywords = matchedKeywords)
    }
}
