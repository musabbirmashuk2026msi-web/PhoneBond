package com.phonebond.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface NotificationRecordDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: NotificationRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSync(record: NotificationRecordEntity): Long

    @Query("SELECT * FROM notification_history ORDER BY postedAtEpochMs DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<NotificationRecordEntity>

    @Query("DELETE FROM notification_history WHERE messageId = :messageId")
    suspend fun delete(messageId: String)

    @Query("DELETE FROM notification_history WHERE postedAtEpochMs < :cutoffEpochMs")
    suspend fun deleteBefore(cutoffEpochMs: Long)

    @Query("DELETE FROM notification_history")
    suspend fun clear()
}
