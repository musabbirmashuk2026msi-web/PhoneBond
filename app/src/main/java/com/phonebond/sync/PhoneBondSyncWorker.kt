package com.phonebond.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.phonebond.BuildConfig
import com.phonebond.core.model.NotificationCategory
import com.phonebond.core.security.AuthenticatedMessageCrypto
import com.phonebond.core.security.EncryptedMessageEnvelope
import com.phonebond.core.security.MessageMetadata
import com.phonebond.core.security.PhoneBondCrypto
import com.phonebond.core.security.ReplayDetectedException
import com.phonebond.database.AcceptedMessageEntity
import com.phonebond.database.EncryptedDatabaseProvider
import com.phonebond.database.NotificationRecordEntity
import com.phonebond.database.SecureDeviceCredentialStore
import com.phonebond.notification.NotificationCapturePolicy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class PhoneBondSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        if (baseUrl.isBlank() || BuildConfig.SUPABASE_ANON_KEY.isBlank()) {
            return@withContext Result.success()
        }

        val provider = runCatching { EncryptedDatabaseProvider(applicationContext) }.getOrElse {
            return@withContext Result.retry()
        }
        val credential = try {
            SecureDeviceCredentialStore(applicationContext)
                .getOrCreateDeviceToken(provider.localAead, provider.deviceIdentity.deviceId)
        } catch (_: Exception) {
            provider.close()
            return@withContext Result.retry()
        }
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val now = System.currentTimeMillis()
        val queue = provider.database.syncQueue()
        queue.deleteExpired(now)
        provider.database.notificationRecords().deleteBefore(
            now - TimeUnit.DAYS.toMillis(
                NotificationCapturePolicy(applicationContext).retentionDays().toLong()
            )
        )

        var hadFailure = false
        try {
            for (record in queue.ready(now, 100)) {
                val envelope = try {
                    com.phonebond.core.security.EncryptedMessageEnvelope.decode(
                        Base64.decode(record.envelopeBytesBase64, Base64.NO_WRAP)
                    )
                } catch (_: Exception) {
                    queue.updateAttempt(
                        record.messageId,
                        "FAILED",
                        record.attemptCount + 1,
                        now + 5 * 60 * 1_000L,
                        "invalid_local_envelope"
                    )
                    continue
                }

                val json = JSONObject()
                    .put("message_id", envelope.metadata.messageId)
                    .put("recipient_device_id", envelope.metadata.recipientDeviceId)
                    .put("recipient_key_version", envelope.metadata.recipientKeyVersion)
                    .put("sender_key_version", envelope.metadata.senderKeyVersion)
                    .put("message_type", envelope.metadata.messageType)
                    .put("metadata", Base64.encodeToString(envelope.metadata.encode(), Base64.NO_WRAP))
                    .put("ciphertext", Base64.encodeToString(envelope.ciphertext, Base64.NO_WRAP))
                    .put("signature", Base64.encodeToString(envelope.signature, Base64.NO_WRAP))

                val request = Request.Builder()
                    .url("$baseUrl/functions/v1/send-message")
                    .header("x-phonebond-device-token", credential)
                    .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                    .post(json.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val response = http.newCall(request).execute()
                response.use {
                    if (it.isSuccessful) {
                        queue.markUploaded(record.messageId)
                    } else {
                        hadFailure = true
                        val delay = backoffMillis(record.attemptCount)
                        queue.updateAttempt(
                            record.messageId,
                            if (it.code in 400..499 && it.code != 429) "FAILED" else "PENDING",
                            record.attemptCount + 1,
                            now + delay,
                            "http_${it.code}"
                        )
                    }
                }
            }
            if (!processIncoming(http, baseUrl, credential, provider)) {
                hadFailure = true
            }

        } catch (_: Exception) {
            hadFailure = true
        } finally {
            provider.close()
        }

        if (hadFailure) Result.retry() else Result.success()
    }

    private fun backoffMillis(attempt: Int): Long =
        (30_000L * (1L shl attempt.coerceIn(0, 5))).coerceAtMost(30 * 60 * 1_000L)

    private suspend fun processIncoming(
        http: OkHttpClient,
        baseUrl: String,
        credential: String,
        provider: EncryptedDatabaseProvider
    ): Boolean {
        val fetchRequest = Request.Builder()
            .url("$baseUrl/functions/v1/fetch-pending")
            .header("x-phonebond-device-token", credential)
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .post(JSONObject().put("limit", 100).toString().toRequestBody("application/json".toMediaType()))
            .build()
        val response = http.newCall(fetchRequest).execute()
        val body = response.use {
            if (!it.isSuccessful) return false
            JSONObject(it.body?.string().orEmpty())
        }
        val messages = body.optJSONArray("messages") ?: return true
        val pairedDao = provider.database.pairedDevices()
        val replayDao = provider.database.acceptedMessages()
        replayDao.deleteExpired(System.currentTimeMillis())
        val policy = NotificationCapturePolicy(applicationContext)
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index) ?: continue
            val id = message.optString("id")
            if (id.isBlank()) continue
            val senderId = message.optString("sender_device_id")
            try {
                val metadata = MessageMetadata.decode(postgresBytea(message.getString("metadata")))
                require(metadata.messageId == id) { "message id mismatch" }
                require(metadata.senderDeviceId == senderId) { "sender id mismatch" }
                require(metadata.recipientDeviceId == provider.deviceIdentity.deviceId) {
                    "recipient id mismatch"
                }
                val peer = pairedDao.get(senderId)
                if (peer == null) {
                    acknowledge(http, baseUrl, credential, id)
                    continue
                }
                val senderIdentity = PhoneBondCrypto.fromPublicKeysets(
                    peer.deviceId,
                    peer.keyVersion,
                    Base64.decode(peer.hybridKeysetBase64, Base64.NO_WRAP),
                    Base64.decode(peer.signingKeysetBase64, Base64.NO_WRAP)
                )
                val envelope = EncryptedMessageEnvelope(
                    metadata = metadata,
                    ciphertext = postgresBytea(message.getString("ciphertext")),
                    signature = postgresBytea(message.getString("signature"))
                )
                var acceptedNotification: IncomingNotification? = null
                try {
                    provider.database.runInTransaction {
                        val plaintext = AuthenticatedMessageCrypto.open(
                            envelope,
                            senderIdentity,
                            provider.deviceIdentity,
                            System.currentTimeMillis()
                        ) { acceptedSenderId, messageId, expiry ->
                            replayDao.insertIfNew(
                                AcceptedMessageEntity(acceptedSenderId, messageId, expiry)
                            ) != -1L
                        }
                        try {
                            val parsed = parseIncomingNotification(plaintext)
                            if (parsed != null &&
                                policy.shouldCapture(
                                    parsed.packageName,
                                    parsed.category,
                                    packageEnabledByDefault = false
                                )
                            ) {
                                val fingerprint = MessageDigest.getInstance("SHA-256")
                                    .digest("$senderId\u0000$id".toByteArray(Charsets.UTF_8))
                                    .joinToString("") { "%02x".format(it) }
                                val record = NotificationRecordEntity(
                                    messageId = id,
                                    sourceDeviceId = senderId,
                                    sourceDeviceName = parsed.sourceDeviceName,
                                    packageName = parsed.packageName,
                                    appName = parsed.appName,
                                    category = parsed.category.name,
                                    title = parsed.title,
                                    content = parsed.content,
                                    otpCode = null,
                                    postedAtEpochMs = parsed.postedAtEpochMs,
                                    expiresAtEpochMs = metadata.expiresAtEpochMs,
                                    dedupeFingerprint = fingerprint,
                                    isRemote = true
                                )
                                if (provider.database.notificationRecords().insertSync(record) != -1L) {
                                    acceptedNotification = parsed
                                }
                            }
                        } finally {
                            plaintext.fill(0)
                        }
                    }
                } catch (_: ReplayDetectedException) {
                    acknowledge(http, baseUrl, credential, id)
                    continue
                } catch (_: Exception) {
                    return false
                }
                acceptedNotification?.let {
                    runCatching { presentRemoteNotification(id, it.appName, it.title, it.content) }
                }
                acknowledge(http, baseUrl, credential, id)
            } catch (_: Exception) {
                return false
            }
        }
        return true
    }

    private fun acknowledge(
        http: OkHttpClient,
        baseUrl: String,
        credential: String,
        messageId: String
    ) {
        val request = Request.Builder()
            .url("$baseUrl/functions/v1/ack-message")
            .header("x-phonebond-device-token", credential)
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .post(
                JSONObject().put("message_id", messageId)
                    .toString().toRequestBody("application/json".toMediaType())
            )
            .build()
        http.newCall(request).execute().use {
            if (!it.isSuccessful) throw IllegalStateException("ack_http_${it.code}")
        }
    }

    private fun postgresBytea(value: String): ByteArray {
        val hex = if (value.startsWith("\\x")) value.substring(2) else value
        require(hex.isNotEmpty() && hex.length % 2 == 0 && hex.matches(Regex("[0-9a-fA-F]+"))) {
            "invalid relay bytes"
        }
        return ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private fun parseIncomingNotification(plaintext: ByteArray): IncomingNotification? {
        val payload = try {
            JSONObject(String(plaintext, Charsets.UTF_8))
        } catch (_: JSONException) {
            return null
        }
        val packageName = payload.optString("package_name").take(256)
        val appName = payload.optString("app_name").take(256)
        val title = payload.optString("title").take(512)
        val content = payload.optString("content").take(4096)
        val category = runCatching {
            NotificationCategory.valueOf(payload.getString("category"))
        }.getOrNull()
        val postedAt = payload.optLong("posted_at", -1)
        if (packageName.isBlank() || category == null || postedAt < 0 ||
            (title.isBlank() && content.isBlank())
        ) return null
        return IncomingNotification(
            packageName = packageName,
            appName = appName,
            category = category,
            title = title,
            content = content,
            postedAtEpochMs = postedAt,
            sourceDeviceName = payload.optString("source_device_name")
                .take(256)
                .ifBlank { "Paired device" }
        )
    }

    private fun presentRemoteNotification(
        messageId: String,
        appName: String,
        title: String,
        content: String
    ) {
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    REMOTE_CHANNEL_ID,
                    "Synchronized notifications",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        manager.notify(
            messageId.hashCode(),
            NotificationCompat.Builder(applicationContext, REMOTE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(if (title.isBlank()) appName else "$appName · $title")
                .setContentText(content)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content))
                .setAutoCancel(true)
                .build()
        )
    }

    companion object {
        private const val REMOTE_CHANNEL_ID = "phonebond_synced_notifications"
    }

    private data class IncomingNotification(
        val packageName: String,
        val appName: String,
        val category: NotificationCategory,
        val title: String,
        val content: String,
        val postedAtEpochMs: Long,
        val sourceDeviceName: String
    )
}
