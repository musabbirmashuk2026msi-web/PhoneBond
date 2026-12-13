package com.phonebond.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AcceptedMessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIfNew(message: AcceptedMessageEntity): Long

    @Query("DELETE FROM accepted_messages WHERE senderDeviceId = :senderId")
    fun deleteFromSender(senderId: String)

    @Query("DELETE FROM accepted_messages WHERE expiresAtEpochMs <= :nowEpochMs")
    fun deleteExpired(nowEpochMs: Long)
}
