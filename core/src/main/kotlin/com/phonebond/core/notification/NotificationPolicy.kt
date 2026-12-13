package com.phonebond.core.notification

import com.phonebond.core.model.NotificationCategory
import com.phonebond.core.otp.OtpDetectionConfig
import com.phonebond.core.otp.OtpDetector

data class NotificationCandidate(
    val sourceDeviceId: String,
    val packageName: String,
    val notificationKey: String,
    val title: String,
    val content: String,
    val postedAtEpochMs: Long
)

data class ClassifiedNotification(
    val candidate: NotificationCandidate,
    val category: NotificationCategory
)

object NotificationClassifier {
    private val knownCategories = mapOf(
        "com.whatsapp" to NotificationCategory.WHATSAPP,
        "com.facebook.orca" to NotificationCategory.MESSENGER,
        "com.google.android.apps.messaging" to NotificationCategory.SMS,
        "com.samsung.android.messaging" to NotificationCategory.SMS,
        "com.android.mms" to NotificationCategory.SMS,
        "com.android.messaging" to NotificationCategory.SMS
    )

    fun classify(
        candidate: NotificationCandidate,
        otpConfig: OtpDetectionConfig = OtpDetectionConfig(),
        categoryOverrides: Map<String, NotificationCategory> = emptyMap()
    ): ClassifiedNotification {
        require(candidate.packageName.isNotBlank()) { "packageName must not be blank" }
        val category = when {
            OtpDetector.detect(candidate.title, candidate.content, otpConfig).isOtp ->
                NotificationCategory.OTP
            else -> categoryOverrides[candidate.packageName]
                ?: knownCategories[candidate.packageName]
                ?: NotificationCategory.OTHER
        }
        return ClassifiedNotification(candidate, category)
    }
}

data class NotificationSyncPolicy(
    val includedPackages: Set<String>,
    val includedCategories: Set<NotificationCategory>,
    val excludedPackages: Set<String> = emptySet(),
    val excludedCategories: Set<NotificationCategory> = emptySet(),
    val excludeSensitive: Boolean = true
)

enum class FilterReason {
    ALLOWED,
    SAME_SOURCE_DEVICE,
    PACKAGE_NOT_SELECTED,
    PACKAGE_EXCLUDED,
    CATEGORY_NOT_SELECTED,
    CATEGORY_EXCLUDED,
    SENSITIVE_CONTENT_EXCLUDED
}

object NotificationFilter {
    fun evaluate(
        notification: ClassifiedNotification,
        localDeviceId: String,
        policy: NotificationSyncPolicy
    ): FilterReason {
        val candidate = notification.candidate
        if (candidate.sourceDeviceId == localDeviceId) return FilterReason.SAME_SOURCE_DEVICE
        if (candidate.packageName in policy.excludedPackages) return FilterReason.PACKAGE_EXCLUDED
        if (notification.category in policy.excludedCategories) return FilterReason.CATEGORY_EXCLUDED
        if (policy.excludeSensitive && notification.category.isSensitive()) {
            return FilterReason.SENSITIVE_CONTENT_EXCLUDED
        }
        if (candidate.packageName !in policy.includedPackages) return FilterReason.PACKAGE_NOT_SELECTED
        if (notification.category !in policy.includedCategories) return FilterReason.CATEGORY_NOT_SELECTED
        return FilterReason.ALLOWED
    }

    private fun NotificationCategory.isSensitive(): Boolean =
        this == NotificationCategory.OTP || this == NotificationCategory.BANKING
}

class DuplicateNotificationGuard(
    private val retentionMillis: Long = 120_000L,
    private val maximumEntries: Int = 2_048
) {
    private val seen = LinkedHashMap<Pair<String, String>, Long>()

    init {
        require(retentionMillis > 0) { "retentionMillis must be positive" }
        require(maximumEntries > 0) { "maximumEntries must be positive" }
    }

    @Synchronized
    fun isDuplicate(sourceDeviceId: String, fingerprint: String, nowEpochMs: Long): Boolean {
        require(sourceDeviceId.isNotBlank()) { "sourceDeviceId must not be blank" }
        require(fingerprint.isNotBlank()) { "fingerprint must not be blank" }
        val cutoff = nowEpochMs - retentionMillis
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value < cutoff) iterator.remove()
        }

        val key = sourceDeviceId to fingerprint
        if (seen.containsKey(key)) return true

        seen[key] = nowEpochMs
        while (seen.size > maximumEntries) {
            val oldest = seen.entries.iterator()
            oldest.next()
            oldest.remove()
        }
        return false
    }
}
