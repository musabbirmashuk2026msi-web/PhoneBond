package com.phonebond.core.logging

import java.util.logging.Level
import java.util.logging.Logger

/** Logging facade that removes common credential and OTP-like digit patterns before output. */
object SafeLogger {
    private val bearerPattern = Regex("Bearer\\s+[A-Za-z0-9._-]+", RegexOption.IGNORE_CASE)
    private val digitsPattern = Regex("(?<!\\w)\\d{4,8}(?!\\w)")

    fun sanitize(message: String): String = message
        .replace(bearerPattern, "Bearer [REDACTED]")
        .replace(digitsPattern, "[DIGITS_REDACTED]")

    fun d(tag: String, message: String) = write(Level.FINE, tag, message)
    fun i(tag: String, message: String) = write(Level.INFO, tag, message)
    fun w(tag: String, message: String) = write(Level.WARNING, tag, message)
    fun e(tag: String, message: String) = write(Level.SEVERE, tag, message)

    private fun write(level: Level, tag: String, message: String) {
        Logger.getLogger("PhoneBond/$tag").log(level, sanitize(message))
    }
}
