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
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class DeviceRegistrationFailure(message: String) : Exception(message)

class DeviceRegistrationRepository(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun register(): String = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        if (baseUrl.isBlank()) {
            throw DeviceRegistrationFailure(
                "Supabase URL is missing from this build. Install an APK built with backend configuration."
            )
        }
        if (!isValidSupabaseProjectUrl(baseUrl)) {
            throw DeviceRegistrationFailure(
                "The configured Supabase URL is invalid. Use https://<project-ref>.supabase.co."
            )
        }
        if (anonKey.isBlank()) {
            throw DeviceRegistrationFailure(
                "Supabase public anon key is missing from this build. Install an APK built with backend configuration."
            )
        }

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

            val response = try {
                http.newCall(request).execute()
            } catch (_: IOException) {
                throw DeviceRegistrationFailure(
                    "Could not reach Supabase. Check your internet connection and project URL, then try again."
                )
            }
            response.use {
                val responseBody = it.body?.string().orEmpty()
                if (!it.isSuccessful) {
                    val errorCode = runCatching {
                        JSONObject(responseBody).optString("error").takeIf { value ->
                            value.matches(Regex("[a-z_]{1,64}"))
                        }
                    }.getOrNull()
                    throw DeviceRegistrationFailure(registrationErrorMessage(it.code, errorCode))
                }
                val registrationSucceeded = runCatching {
                    JSONObject(responseBody).optBoolean("ok", false)
                }.getOrDefault(false)
                if (!registrationSucceeded) {
                    throw DeviceRegistrationFailure(
                        "Supabase returned an unexpected registration response. Check that the latest register-device function is deployed."
                    )
                }
                "Registered as ${provider.deviceIdentity.deviceId}"
            }
        }
    }

    private fun registrationErrorMessage(statusCode: Int, errorCode: String?): String =
        when (errorCode) {
            "device_auth_required", "invalid_device" ->
                "Supabase rejected device authentication. Check that the latest register-device function is deployed."
            "device_id_conflict" ->
                "This device ID is already registered with different credentials. Reset this app's local data or contact support."
            "invalid_request", "request_too_large" ->
                "Supabase rejected the registration request. Update the app and deploy the latest backend functions."
            "registration_failed" ->
                "Supabase could not save this device. Check that all required migrations are deployed and the service-role key is configured only in Supabase."
            else -> when (statusCode) {
                401, 403 ->
                    "Supabase rejected the request. Check the project's public anon key and function configuration."
                404 ->
                    "The register-device function was not found. Deploy the Supabase Edge Functions."
                429 ->
                    "Supabase is rate-limiting registration. Wait a little and try again."
                in 500..599 ->
                    "Supabase encountered a server error (HTTP $statusCode). Try again later."
                else ->
                    "Supabase rejected registration (HTTP $statusCode). Check the backend setup and deployed functions."
            }
        }
}
