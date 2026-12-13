package com.phonebond.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SyncQueueDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(record: SyncQueueEntity): Long

    @Query(
        "SELECT * FROM sync_queue WHERE state = 'PENDING' " +
            "AND expiresAtEpochMs > :nowEpochMs " +
            "AND nextAttemptEpochMs <= :nowEpochMs " +
            "ORDER BY createdAtEpochMs ASC LIMIT :limit"
    )
    suspend fun ready(nowEpochMs: Long, limit: Int = 100): List<SyncQueueEntity>

    @Query("UPDATE sync_queue SET state=:state, attemptCount=:attemptCount, nextAttemptEpochMs=:nextAttemptEpochMs, lastErrorSafe=:lastErrorSafe WHERE messageId=:messageId")
    suspend fun updateAttempt(
        messageId: String,
        state: String,
        attemptCount: Int,
        nextAttemptEpochMs: Long,
        lastErrorSafe: String?
    )

    @Query("UPDATE sync_queue SET state='UPLOADED', lastErrorSafe=NULL WHERE messageId=:messageId")
    suspend fun markUploaded(messageId: String)

    @Query("DELETE FROM sync_queue WHERE expiresAtEpochMs <= :nowEpochMs")
    suspend fun deleteExpired(nowEpochMs: Long)

    @Query("DELETE FROM sync_queue WHERE recipientDeviceId = :recipientDeviceId")
    suspend fun deleteForRecipient(recipientDeviceId: String)

    @Query("DELETE FROM sync_queue")
    suspend fun clear()
}
