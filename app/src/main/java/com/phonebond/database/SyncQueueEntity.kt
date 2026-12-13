package com.phonebond.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sync_queue",
    indices = [
        Index(value = ["recipientDeviceId", "state"]),
        Index(value = ["expiresAtEpochMs"])
    ]
)
data class SyncQueueEntity(
    @PrimaryKey val messageId: String,
    val recipientDeviceId: String,
    val envelopeBytesBase64: String,
    val metadataBytesBase64: String,
    val state: String,
    val attemptCount: Int,
    val nextAttemptEpochMs: Long,
    val expiresAtEpochMs: Long,
    val lastErrorSafe: String?,
    val createdAtEpochMs: Long
)
