package com.phonebond.database

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.Aead
import java.security.SecureRandom

class SecureDeviceCredentialStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun getOrCreateDeviceToken(aead: Aead, deviceId: String): String {
        val stored = preferences.getString(TOKEN_KEY, null)
        if (stored != null) {
            val encrypted = Base64.decode(stored, Base64.NO_WRAP)
            val token = aead.decrypt(encrypted, associatedData(deviceId))
            return token.toString(Charsets.US_ASCII)
        }

        val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val token = Base64.encodeToString(random, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val ciphertext = aead.encrypt(token.toByteArray(Charsets.US_ASCII), associatedData(deviceId))
        val saved = preferences.edit()
            .putString(TOKEN_KEY, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .commit()
        random.fill(0)
        if (!saved) throw IllegalStateException("Could not save device credential")
        return token
    }

    fun clear() {
        if (!preferences.edit().remove(TOKEN_KEY).commit()) {
            throw IllegalStateException("Could not remove device credential")
        }
    }

    private fun associatedData(deviceId: String): ByteArray =
        "PhoneBond/device-credential/v1/$deviceId".toByteArray(Charsets.UTF_8)

    companion object {
        private const val PREFERENCES = "phonebond_device_credentials"
        private const val TOKEN_KEY = "wrapped_device_token"
    }
}
