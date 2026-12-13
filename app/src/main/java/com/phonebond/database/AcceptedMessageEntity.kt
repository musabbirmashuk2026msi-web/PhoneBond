package com.phonebond.database

import androidx.room.Entity

@Entity(
    tableName = "accepted_messages",
    primaryKeys = ["senderDeviceId", "messageId"],
    indices = [androidx.room.Index(value = ["expiresAtEpochMs"])]
)
data class AcceptedMessageEntity(
    val senderDeviceId: String,
    val messageId: String,
    val expiresAtEpochMs: Long
)
