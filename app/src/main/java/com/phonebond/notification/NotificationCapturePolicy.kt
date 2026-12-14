package com.phonebond.notification

import android.content.Context
import com.phonebond.core.model.NotificationCategory
import org.json.JSONObject

private const val PREFS_NAME = "phonebond_notification_policy"
private const val SELECTED_PACKAGES = "selected_packages"
private const val EXCLUDED_PACKAGES = "excluded_packages"
private const val EXCLUDE_SENSITIVE = "exclude_sensitive"
private const val INCLUDED_CATEGORIES = "included_categories"
private const val CATEGORY_OVERRIDES = "category_overrides"
private const val RETENTION_DAYS = "retention_days"

data class NotificationCaptureSettings(
    val selectedPackages: Set<String>,
    val excludedPackages: Set<String>,
    val excludeSensitive: Boolean,
    val includedCategories: Set<NotificationCategory>,
    val categoryOverrides: Map<String, NotificationCategory>
)

class NotificationCapturePolicy(private val context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): NotificationCaptureSettings {
        val selected = preferences.getStringSet(SELECTED_PACKAGES, emptySet()).orEmpty()
        val excluded = preferences.getStringSet(EXCLUDED_PACKAGES, emptySet()).orEmpty()
        val includedCategoryNames = preferences.getStringSet(
            INCLUDED_CATEGORIES,
            setOf(
                NotificationCategory.SMS.name,
                NotificationCategory.WHATSAPP.name,
                NotificationCategory.MESSENGER.name,
                NotificationCategory.OTHER.name
            )
        ).orEmpty()
        val includedCategories = includedCategoryNames.mapNotNull { name ->
            runCatching { NotificationCategory.valueOf(name) }.getOrNull()
        }.toSet()
        val overrides = JSONObject(preferences.getString(CATEGORY_OVERRIDES, "{}").orEmpty())
        val categoryOverrides = buildMap {
            for (packageName in overrides.keys()) {
                val category = runCatching {
                    NotificationCategory.valueOf(overrides.getString(packageName))
                }.getOrNull()
                if (category != null) put(packageName, category)
            }
        }
        return NotificationCaptureSettings(
            selectedPackages = selected.toSet(),
            excludedPackages = excluded.toSet(),
            excludeSensitive = preferences.getBoolean(EXCLUDE_SENSITIVE, true),
            includedCategories = includedCategories,
            categoryOverrides = categoryOverrides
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

    fun setIncludedCategories(categories: Set<NotificationCategory>) {
        preferences.edit().putStringSet(
            INCLUDED_CATEGORIES,
            categories.map { it.name }.toSet()
        ).apply()
    }

    fun setCategoryOverride(packageName: String, category: NotificationCategory?) {
        val overrides = JSONObject(preferences.getString(CATEGORY_OVERRIDES, "{}").orEmpty())
        if (category == null) overrides.remove(packageName)
        else overrides.put(packageName, category.name)
        preferences.edit().putString(CATEGORY_OVERRIDES, overrides.toString()).apply()
    }

    fun retentionDays(): Int =
        preferences.getInt(RETENTION_DAYS, 30).coerceIn(1, 365)

    fun setRetentionDays(days: Int) {
        preferences.edit().putInt(RETENTION_DAYS, days.coerceIn(1, 365)).apply()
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
        if (category !in settings.includedCategories) return false
        if (settings.selectedPackages.isEmpty()) return false
        return packageName in settings.selectedPackages
    }
}
