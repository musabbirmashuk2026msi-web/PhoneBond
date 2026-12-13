package com.phonebond.sync

import android.content.Context
import android.util.Base64
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.phonebond.BuildConfig
import com.phonebond.database.EncryptedDatabaseProvider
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
        val credential = applicationContext
            .getSharedPreferences("phonebond_device_credentials", Context.MODE_PRIVATE)
            .getString("device_token", null)
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        if (credential.isNullOrBlank() || baseUrl.isBlank() || BuildConfig.SUPABASE_ANON_KEY.isBlank()) {
            return@withContext Result.success()
        }

        val provider = runCatching { EncryptedDatabaseProvider(applicationContext) }.getOrElse {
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
                        queue.markDelivered(record.messageId)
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

            fetchAndRecordAcknowledgements(
                baseUrl,
                credential,
                http
            )
        } catch (_: Exception) {
            hadFailure = true
        } finally {
            provider.close()
        }

        if (hadFailure) Result.retry() else Result.success()
    }

    private fun fetchAndRecordAcknowledgements(
        baseUrl: String,
        credential: String,
        http: OkHttpClient
    ) {
        val fetchJson = """{"limit":100}"""
        val fetchRequest = Request.Builder()
            .url("$baseUrl/functions/v1/fetch-pending")
            .header("x-phonebond-device-token", credential)
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .post(fetchJson.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(fetchRequest).execute().use { response ->
            if (!response.isSuccessful) return
            val payload = JSONObject(response.body?.string().orEmpty())
            val messages = payload.optJSONArray("messages") ?: return
            for (index in 0 until messages.length()) {
                val message = messages.getJSONObject(index)
                val envelope = EncryptedEnvelopeRecord(
                    messageId = message.optString("id"),
                    senderDeviceId = message.optString("sender_device_id"),
                    recipientDeviceId = message.optString("recipient_device_id"),
                    senderKeyVersion = message.optInt("sender_key_version"),
                    recipientKeyVersion = message.optInt("recipient_key_version"),
                    messageType = message.optString("message_type"),
                    metadataBase64 = message.optString("metadata"),
                    ciphertextBase64 = message.optString("ciphertext"),
                    signatureBase64 = message.optString("signature")
                )
                if (envelope.messageId.isBlank()) continue

                val ackJson = JSONObject().put("message_id", envelope.messageId).toString()
                val ackRequest = Request.Builder()
                    .url("$baseUrl/functions/v1/ack-message")
                    .header("x-phonebond-device-token", credential)
                    .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                    .post(ackJson.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(ackRequest).execute().close()
            }
        }
    }

    private fun backoffMillis(attempt: Int): Long =
        (30_000L * (1L shl attempt.coerceIn(0, 5))).coerceAtMost(30 * 60 * 1_000L)

    private data class EncryptedEnvelopeRecord(
        val messageId: String,
        val senderDeviceId: String,
        val recipientDeviceId: String,
        val senderKeyVersion: Int,
        val recipientKeyVersion: Int,
        val messageType: String,
        val metadataBase64: String,
        val ciphertextBase64: String,
        val signatureBase64: String
    )
}
