package com.phonebond.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "paired_devices")
data class PairedDeviceEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val keyVersion: Int,
    val hybridKeysetBase64: String,
    val signingKeysetBase64: String,
    val safetyNumber: String,
    val pairedAtEpochMs: Long
)
