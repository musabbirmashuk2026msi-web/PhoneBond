package com.phonebond.sync

import android.content.Context
import android.util.Base64
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.phonebond.BuildConfig
import com.phonebond.database.EncryptedDatabaseProvider
import com.phonebond.database.SecureDeviceCredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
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
                            "PENDING",
                            record.attemptCount + 1,
                            now + delay,
                            "http_${it.code}"
                        )
                    }
                }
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
}
