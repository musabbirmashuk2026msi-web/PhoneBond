package com.phonebond.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [NotificationRecordEntity::class, SyncQueueEntity::class],
    version = 2,
    exportSchema = false
)
abstract class PhoneBondDatabase : RoomDatabase() {
    abstract fun notificationRecords(): NotificationRecordDao
    abstract fun syncQueue(): SyncQueueDao
}
