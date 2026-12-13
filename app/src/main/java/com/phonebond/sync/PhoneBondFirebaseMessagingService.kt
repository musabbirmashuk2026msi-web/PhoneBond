package com.phonebond.sync

import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class PhoneBondFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["channel"] != "phonebond-sync-wakeup") return
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            "phonebond-sync-wakeup",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<PhoneBondSyncWorker>().build()
        )
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        applicationContext
            .getSharedPreferences("phonebond_fcm", MODE_PRIVATE)
            .edit()
            .putString("fcm_token", token)
            .apply()
    }
}
