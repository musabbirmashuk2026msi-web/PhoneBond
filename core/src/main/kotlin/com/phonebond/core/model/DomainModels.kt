package com.phonebond.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class NotificationCategory(val displayName: String) {
    OTP("OTP"), SMS("SMS"), WHATSAPP("WhatsApp"), MESSENGER("Messenger"), BANKING("Banking"), OTHER("Other")
}

@Serializable
enum class SyncState {
    PENDING_UPLOAD, UPLOADED, DELIVERED, FAILED, RECEIVED_REMOTE, EXPIRED
}

@Serializable
enum class PairStatus {
    PENDING_SCAN, AWAITING_VERIFICATION, ACTIVE, REVOKED
}

@Serializable
enum class ControlEventType {
    MARK_READ, DELETE_MESSAGE, KEY_ROTATED
}

@Serializable
data class NotificationPayload(
    val messageId: String,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val packageName: String,
    val appName: String,
    val category: NotificationCategory,
    val title: String,
    val content: String,
    val otpCode: String? = null,
    val postedAtEpochMs: Long,
    val expiresAtEpochMs: Long? = null,
    val dedupeFingerprint: String
)

@Serializable
data class ControlPayload(
    val eventId: String,
    val eventType: ControlEventType,
    val targetMessageId: String? = null,
    val newPublicKeyBase64: String? = null,
    val keyVersion: Int? = null,
    val timestampEpochMs: Long
)

@Serializable
data class SyncEnvelopePayload(
    val kind: String,
    val notification: NotificationPayload? = null,
    val control: ControlPayload? = null
)
