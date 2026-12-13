package com.phonebond.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        NotificationRecordEntity::class,
        SyncQueueEntity::class,
        PairedDeviceEntity::class,
        AcceptedMessageEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class PhoneBondDatabase : RoomDatabase() {
    abstract fun notificationRecords(): NotificationRecordDao
    abstract fun syncQueue(): SyncQueueDao
    abstract fun pairedDevices(): PairedDeviceDao
    abstract fun acceptedMessages(): AcceptedMessageDao
}
