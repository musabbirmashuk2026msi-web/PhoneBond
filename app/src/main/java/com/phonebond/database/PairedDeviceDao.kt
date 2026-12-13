package com.phonebond.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface PairedDeviceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: PairedDeviceEntity)

    @Query("SELECT * FROM paired_devices ORDER BY pairedAtEpochMs DESC")
    suspend fun getAll(): List<PairedDeviceEntity>

    @Query("SELECT * FROM paired_devices WHERE deviceId = :deviceId LIMIT 1")
    suspend fun get(deviceId: String): PairedDeviceEntity?

    @Query("DELETE FROM paired_devices WHERE deviceId = :deviceId")
    suspend fun delete(deviceId: String)
}
