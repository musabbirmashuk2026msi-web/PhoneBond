package com.phonebond.backend

import android.content.Context
import android.util.Base64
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
import java.security.MessageDigest

class DeviceRegistrationRepository(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun register(): String = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val anonKey = BuildConfig.SUPABASE_ANON_KEY
        require(baseUrl.startsWith("https://")) { "A valid HTTPS Supabase URL is required." }
        require(anonKey.isNotBlank()) { "Configure the Supabase anon key before registration." }

        EncryptedDatabaseProvider(context).use { provider ->
            val identity = provider.deviceIdentity.publicIdentity
            val token = SecureDeviceCredentialStore(context)
                .getOrCreateDeviceToken(provider.localAead, provider.deviceIdentity.deviceId)
            val packageManager = context.packageManager
            val appName = context.applicationInfo.loadLabel(packageManager).toString()
            val fcmToken = context.getSharedPreferences("phonebond_fcm", Context.MODE_PRIVATE)
                .getString("fcm_token", null)
                ?.takeIf { it.isNotBlank() }
            val fcmTokenHash = fcmToken?.let {
                MessageDigest.getInstance("SHA-256")
                    .digest(it.toByteArray(Charsets.UTF_8))
                    .joinToString("") { byte -> "%02x".format(byte) }
            }
            val requestBody = JSONObject()
                .put("device_id", provider.deviceIdentity.deviceId)
                .put("name", android.os.Build.MODEL.take(64).ifBlank { appName })
                .put("public_hybrid_keyset", Base64.encodeToString(identity.hybridKeyset, Base64.NO_WRAP))
                .put("public_signing_keyset", Base64.encodeToString(identity.signingKeyset, Base64.NO_WRAP))
                .apply {
                    fcmTokenHash?.let { put("fcm_token_hash", it) }
                }
                .toString()
                .toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url("$baseUrl/functions/v1/register-device")
                .header("apikey", anonKey)
                .header("x-phonebond-device-token", token)
                .post(requestBody)
                .build()

            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Device registration failed (HTTP ${response.code}).")
                }
                "Registered as ${provider.deviceIdentity.deviceId}"
            }
        }
    }
}
