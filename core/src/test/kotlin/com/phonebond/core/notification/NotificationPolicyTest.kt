package com.phonebond.core.notification

import com.phonebond.core.model.NotificationCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPolicyTest {
    @Test
    fun classifiesKnownAppsAndLocallyDetectedOtp() {
        val whatsapp = NotificationClassifier.classify(candidate(packageName = "com.whatsapp"))
        val otp = NotificationClassifier.classify(
            candidate(packageName = "com.whatsapp", title = "Your OTP", content = "Use code 482913")
        )

        assertEquals(NotificationCategory.WHATSAPP, whatsapp.category)
        assertEquals(NotificationCategory.OTP, otp.category)
    }

    @Test
    fun filterRequiresExplicitPackageAndCategorySelectionAndExcludesSensitiveByDefault() {
        val regular = NotificationClassifier.classify(candidate())
        val otp = NotificationClassifier.classify(
            candidate(title = "Verification code", content = "Use code 482913")
        )
        val policy = NotificationSyncPolicy(
            includedPackages = setOf("com.example.app"),
            includedCategories = setOf(NotificationCategory.OTHER, NotificationCategory.OTP)
        )

        assertEquals(
            FilterReason.ALLOWED,
            NotificationFilter.evaluate(regular, "device-b", policy)
        )
        assertEquals(
            FilterReason.SENSITIVE_CONTENT_EXCLUDED,
            NotificationFilter.evaluate(otp, "device-b", policy)
        )
        assertEquals(
            FilterReason.SAME_SOURCE_DEVICE,
            NotificationFilter.evaluate(regular, "device-a", policy)
        )
    }

    @Test
    fun duplicateGuardScopesFingerprintsBySourceAndExpiresEntries() {
        val guard = DuplicateNotificationGuard(retentionMillis = 1_000L)

        assertFalse(guard.isDuplicate("device-a", "fingerprint", 10_000L))
        assertTrue(guard.isDuplicate("device-a", "fingerprint", 10_500L))
        assertFalse(guard.isDuplicate("device-b", "fingerprint", 10_500L))
        assertFalse(guard.isDuplicate("device-a", "fingerprint", 11_001L))
    }

    private fun candidate(
        packageName: String = "com.example.app",
        title: String = "Update",
        content: String = "A regular notification",
        sourceDeviceId: String = "device-a"
    ) = NotificationCandidate(
        sourceDeviceId = sourceDeviceId,
        packageName = packageName,
        notificationKey = "key-1",
        title = title,
        content = content,
        postedAtEpochMs = 10_000L
    )
}
