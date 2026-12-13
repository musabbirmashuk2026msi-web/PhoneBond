package com.phonebond.notification

import android.content.Context
import com.phonebond.core.model.NotificationCategory

private const val PREFS_NAME = "phonebond_notification_policy"
private const val SELECTED_PACKAGES = "selected_packages"
private const val EXCLUDED_PACKAGES = "excluded_packages"
private const val EXCLUDE_SENSITIVE = "exclude_sensitive"

data class NotificationCaptureSettings(
    val selectedPackages: Set<String>,
    val excludedPackages: Set<String>,
    val excludeSensitive: Boolean
)

class NotificationCapturePolicy(private val context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): NotificationCaptureSettings {
        val selected = preferences.getStringSet(SELECTED_PACKAGES, emptySet()).orEmpty()
        val excluded = preferences.getStringSet(EXCLUDED_PACKAGES, emptySet()).orEmpty()
        return NotificationCaptureSettings(
            selectedPackages = selected.toSet(),
            excludedPackages = excluded.toSet(),
            excludeSensitive = preferences.getBoolean(EXCLUDE_SENSITIVE, true)
        )
    }

    fun setSelectedPackages(packages: Set<String>) {
        preferences.edit()
            .putStringSet(SELECTED_PACKAGES, packages.toSet())
            .apply()
    }

    fun setExcludedPackages(packages: Set<String>) {
        preferences.edit()
            .putStringSet(EXCLUDED_PACKAGES, packages.toSet())
            .apply()
    }

    fun setExcludeSensitive(excludeSensitive: Boolean) {
        preferences.edit()
            .putBoolean(EXCLUDE_SENSITIVE, excludeSensitive)
            .apply()
    }

    fun shouldCapture(
        packageName: String,
        category: NotificationCategory,
        packageEnabledByDefault: Boolean
    ): Boolean {
        val settings = read()
        if (packageName in settings.excludedPackages) return false
        if (settings.excludeSensitive &&
            (category == NotificationCategory.OTP || category == NotificationCategory.BANKING)
        ) return false
        if (settings.selectedPackages.isEmpty()) return false
        return packageName in settings.selectedPackages
    }
}
