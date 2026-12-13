package com.phonebond.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "notification_history",
    indices = [
        Index(value = ["sourceDeviceId", "dedupeFingerprint"], unique = true),
        Index(value = ["postedAtEpochMs"])
    ]
)
data class NotificationRecordEntity(
    @PrimaryKey val messageId: String,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val packageName: String,
    val appName: String,
    val category: String,
    val title: String,
    val content: String,
    val otpCode: String?,
    val postedAtEpochMs: Long,
    val expiresAtEpochMs: Long?,
    val dedupeFingerprint: String,
    val isRemote: Boolean
)
