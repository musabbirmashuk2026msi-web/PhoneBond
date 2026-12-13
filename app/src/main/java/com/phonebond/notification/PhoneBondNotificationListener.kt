package com.phonebond.notification

import android.app.Notification
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.phonebond.core.model.NotificationCategory
import com.phonebond.core.notification.NotificationCandidate
import com.phonebond.core.notification.NotificationClassifier
import com.phonebond.core.notification.DuplicateNotificationGuard
import com.phonebond.database.EncryptedDatabaseProvider
import com.phonebond.database.NotificationRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.UUID
import com.phonebond.core.logging.SafeLogger

class PhoneBondNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val duplicateGuard = DuplicateNotificationGuard()

    @Volatile
    private var databaseProvider: EncryptedDatabaseProvider? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        databaseProvider = try {
            EncryptedDatabaseProvider(applicationContext)
        } catch (failure: Exception) {
            SafeLogger.e(
                "NotificationListener",
                "Encrypted database initialization failed (${failure.javaClass.simpleName})"
            )
            null
        }
    }

    override fun onListenerDisconnected() {
        databaseProvider?.close()
        databaseProvider = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        scope.cancel()
        databaseProvider?.close()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val notification = sbn ?: return
        val provider = databaseProvider ?: return

        val packageName = notification.packageName
            .takeIf { it.isNotBlank() && it.length <= 256 }
            ?: return
        if (packageName == applicationContext.packageName) return

        val androidNotification = notification.notification
        val title = extractText(androidNotification, Notification.EXTRA_TITLE)
        val content = extractText(androidNotification, Notification.EXTRA_TEXT)
        val textLines = extractTextLines(androidNotification)
        val fullContent = (listOf(content) + textLines)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")
            .take(4096)
        if (title.isBlank() && fullContent.isBlank()) return

        val localDeviceId = provider.deviceIdentity.deviceId
        val candidate = NotificationCandidate(
            sourceDeviceId = localDeviceId,
            packageName = packageName,
            notificationKey = notification.key,
            title = title.take(512),
            content = fullContent,
            postedAtEpochMs = notification.postTime
        )
        val capturePolicy = NotificationCapturePolicy(applicationContext)
        val settings = capturePolicy.read()
        val classified = NotificationClassifier.classify(
            candidate,
            categoryOverrides = settings.categoryOverrides
        )
        if (!capturePolicy.shouldCapture(
                packageName,
                classified.category,
                packageEnabledByDefault = false
            )
        ) return

        val fingerprint = fingerprint(
            sourceDeviceId = localDeviceId,
            packageName = packageName,
            notificationKey = notification.key,
            title = title,
            content = fullContent
        )
        if (duplicateGuard.isDuplicate(localDeviceId, fingerprint, System.currentTimeMillis())) return

        val appName = applicationName(packageName)
        val otpCode = com.phonebond.core.otp.OtpDetector.detect(
            title,
            fullContent,
            com.phonebond.core.otp.OtpDetectionConfig()
        ).takeIf { it.isOtp }?.code

        scope.launch {
            val record = NotificationRecordEntity(
                messageId = UUID.randomUUID().toString(),
                sourceDeviceId = localDeviceId,
                sourceDeviceName = Build.MANUFACTURER
                    .trim()
                    .takeIf { it.isNotBlank() }
                    ?: Build.MODEL,
                packageName = packageName,
                appName = appName,
                category = classified.category.name,
                title = title.take(512),
                content = fullContent,
                otpCode = otpCode,
                postedAtEpochMs = notification.postTime,
                expiresAtEpochMs = classified.category.let {
                    if (it == NotificationCategory.OTP) {
                        notification.postTime + 10 * 60 * 1_000L
                    } else null
                },
                dedupeFingerprint = fingerprint,
                isRemote = false
            )
            try {
                provider.database.notificationRecords().insert(record)
            } catch (failure: Exception) {
                SafeLogger.e(
                    "NotificationListener",
                    "Could not store notification (${failure.javaClass.simpleName})"
                )
            }
        }
    }

    private fun extractText(notification: Notification, key: String): String {
        val extras = notification.extras
        val charSequence = extras?.getCharSequence(key)
        return charSequence?.toString()?.take(4096).orEmpty()
    }

    private fun extractTextLines(notification: Notification): List<String> {
        val extras = notification.extras ?: return emptyList()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.take(4096) }
            .orEmpty()
        return lines
    }

    private fun applicationName(packageName: String): String {
        return runCatching {
            val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(applicationInfo).toString().take(256)
        }.getOrDefault(packageName.take(256))
    }

    private fun fingerprint(
        sourceDeviceId: String,
        packageName: String,
        notificationKey: String,
        title: String,
        content: String
    ): String {
        val canonical = buildString {
            append(sourceDeviceId).append('\u0000')
            append(packageName).append('\u0000')
            append(notificationKey).append('\u0000')
            append(title).append('\u0000')
            append(content)
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun componentName(context: android.content.Context): ComponentName =
            ComponentName(context, PhoneBondNotificationListener::class.java)
    }
}
