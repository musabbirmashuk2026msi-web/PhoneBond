package com.phonebond.backend

import android.content.Context
import android.util.Base64
import com.phonebond.BuildConfig
import com.phonebond.core.pairing.PairingOffer
import com.phonebond.core.pairing.PairingToken
import com.phonebond.core.security.PhoneBondCrypto
import com.phonebond.core.security.PublicDeviceIdentity
import com.phonebond.database.EncryptedDatabaseProvider
import com.phonebond.database.PairedDeviceEntity
import com.phonebond.database.SecureDeviceCredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class PairingRole { INITIATOR, RESPONDER }

data class PendingPairing(
    val pairingId: String,
    val role: PairingRole,
    val offer: String,
    val peerDeviceId: String?,
    val peerName: String?,
    val peerKeyVersion: Int?,
    val peerHybridKeysetBase64: String?,
    val peerSigningKeysetBase64: String?,
    val safetyNumber: String?,
    val expiresAtEpochMs: Long
)

data class PairingProgress(
    val status: String,
    val pending: PendingPairing
)

class PairingRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun createOffer(): PendingPairing = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use { provider ->
            val ownIdentity = provider.deviceIdentity.publicIdentity
            val encodedIdentity = encodeIdentity(
                provider.deviceIdentity.deviceId,
                provider.deviceIdentity.keyVersion,
                ownIdentity.hybridKeyset,
                ownIdentity.signingKeyset
            )
            val token = PairingToken.create()
            val response = authorizedPost(
                provider,
                "create-pairing",
                JSONObject()
                    .put("token_hash", PairingToken.hash(token).toHex())
                    .put("initiator_public_key", standardBase64(ownIdentity.hybridKeyset))
            )
            val pairingId = response.getString("pairing_id")
            val expiresAt = response.getString("expires_at").let {
                java.time.Instant.parse(it).toEpochMilli()
            }
            val offer = PairingOffer(
                protocolVersion = 1,
                pairingId = pairingId,
                initiatorDeviceId = provider.deviceIdentity.deviceId,
                initiatorPublicIdentityBase64 = encodedIdentity,
                rawTokenBase64Url = token,
                expiresAtEpochMs = expiresAt
            ).encode()
            PendingPairing(
                pairingId = pairingId,
                role = PairingRole.INITIATOR,
                offer = offer,
                peerDeviceId = null,
                peerName = null,
                peerKeyVersion = null,
                peerHybridKeysetBase64 = null,
                peerSigningKeysetBase64 = null,
                safetyNumber = null,
                expiresAtEpochMs = expiresAt
            ).also { savePending(it, provider) }
        }
    }

    suspend fun claimOffer(encodedOffer: String): PendingPairing = withContext(Dispatchers.IO) {
        val offer = PairingOffer.decode(encodedOffer, System.currentTimeMillis())
        val initiator = decodeIdentity(offer.initiatorPublicIdentityBase64)
        require(initiator.deviceId == offer.initiatorDeviceId) { "Pairing QR identity does not match its device ID." }
        EncryptedDatabaseProvider(appContext).use { provider ->
            val ownIdentity = provider.deviceIdentity.publicIdentity
            val response = authorizedPost(
                provider,
                "claim-pairing",
                JSONObject()
                    .put("token_hash", PairingToken.hash(offer.rawTokenBase64Url).toHex())
                    .put("responder_public_key", standardBase64(ownIdentity.hybridKeyset))
            )
            val registeredHybrid = decodeBase64(response.getString("initiator_public_hybrid_keyset"))
            val registeredSigning = decodeBase64(response.getString("initiator_public_signing_keyset"))
            require(initiator.keyVersion == response.getInt("initiator_key_version")) {
                "Pairing QR has a stale initiator key version."
            }
            require(initiator.publicIdentity.hybridKeyset.contentEquals(registeredHybrid) &&
                initiator.publicIdentity.signingKeyset.contentEquals(registeredSigning)
            ) { "Pairing QR identity does not match the registered device." }
            val safetyNumber = PairingToken.safetyNumber(
                offer.initiatorPublicIdentityBase64,
                encodeIdentity(
                    provider.deviceIdentity.deviceId,
                    provider.deviceIdentity.keyVersion,
                    ownIdentity.hybridKeyset,
                    ownIdentity.signingKeyset
                ),
                offer.pairingId
            )
            PendingPairing(
                pairingId = response.getString("pairing_id"),
                role = PairingRole.RESPONDER,
                offer = encodedOffer,
                peerDeviceId = initiator.deviceId,
                peerName = "PhoneBond device",
                peerKeyVersion = initiator.keyVersion,
                peerHybridKeysetBase64 = base64(initiator.publicIdentity.hybridKeyset),
                peerSigningKeysetBase64 = base64(initiator.publicIdentity.signingKeyset),
                safetyNumber = safetyNumber,
                expiresAtEpochMs = offer.expiresAtEpochMs
            ).also { savePending(it, provider) }
        }
    }

    suspend fun getPending(): PendingPairing? = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use(::loadPending)
    }

    suspend fun refreshPending(): PairingProgress = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use { provider ->
            val current = loadPending(provider)
                ?: throw IllegalStateException("There is no pairing in progress.")
            val response = authorizedPost(
                provider,
                "get-pairing-status",
                JSONObject().put("pairing_id", current.pairingId)
            )
            val refreshed = updateFromStatus(current, response)
            savePending(refreshed, provider)
            if (response.optString("status") == "confirmed") {
                persistPeer(provider, refreshed)
                clearPending()
            }
            PairingProgress(response.optString("status", "unknown"), refreshed)
        }
    }

    suspend fun confirmSafetyNumber(): PairingProgress = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use { provider ->
            val current = loadPending(provider)
                ?: throw IllegalStateException("There is no pairing in progress.")
            val safetyNumber = current.safetyNumber
                ?: throw IllegalStateException("Wait for the peer device to join before confirming.")
            authorizedPost(
                provider,
                "confirm-pairing",
                JSONObject()
                    .put("pairing_id", current.pairingId)
                    .put("safety_fingerprint", safetyNumber)
            )
            val response = authorizedPost(
                provider,
                "get-pairing-status",
                JSONObject().put("pairing_id", current.pairingId)
            )
            val refreshed = updateFromStatus(current, response)
            savePending(refreshed, provider)
            if (response.optString("status") == "confirmed") {
                persistPeer(provider, refreshed)
                clearPending()
            }
            PairingProgress(response.optString("status", "unknown"), refreshed)
        }
    }

    suspend fun cancelPending() = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use { provider ->
            val current = loadPending(provider) ?: return@use
            authorizedPost(
                provider,
                "cancel-pairing",
                JSONObject().put("pairing_id", current.pairingId)
            )
        }
        clearPending()
    }

    suspend fun listPairedDevices(): List<PairedDeviceEntity> = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use { it.database.pairedDevices().getAll() }
    }

    suspend fun revokePeer(peerDeviceId: String) = withContext(Dispatchers.IO) {
        EncryptedDatabaseProvider(appContext).use { provider ->
            authorizedPost(
                provider,
                "revoke-pair",
                JSONObject().put("peer_device_id", peerDeviceId)
            )
            provider.database.pairedDevices().delete(peerDeviceId)
            provider.database.syncQueue().deleteForRecipient(peerDeviceId)
            provider.database.acceptedMessages().deleteFromSender(peerDeviceId)
        }
    }

    private fun updateFromStatus(current: PendingPairing, response: JSONObject): PendingPairing {
        val peerId = response.optString("peer_device_id").takeIf { it.isNotBlank() && it != "null" }
            ?: return current.copy(safetyNumber = null)
        val hybrid = decodeBase64(response.getString("peer_public_hybrid_keyset"))
        val signing = decodeBase64(response.getString("peer_public_signing_keyset"))
        val peerVersion = response.getInt("peer_key_version")
        val peerIdentity = PhoneBondCrypto.fromPublicKeysets(peerId, peerVersion, hybrid, signing)
        if (current.peerDeviceId != null) {
            require(current.peerDeviceId == peerId && current.peerKeyVersion == peerVersion) {
                "Peer device identity changed during pairing."
            }
            require(
                decodeBase64(current.peerHybridKeysetBase64 ?: "").contentEquals(hybrid) &&
                    decodeBase64(current.peerSigningKeysetBase64 ?: "").contentEquals(signing)
            ) {
                "Peer public keys changed during pairing."
            }
        }
        val offer = PairingOffer.decode(current.offer, 0)
        val initiatorIdentity = decodeIdentity(offer.initiatorPublicIdentityBase64)
        val safety = if (current.role == PairingRole.INITIATOR) {
            PairingToken.safetyNumber(
                initiatorIdentity.encoded,
                peerIdentity.encodedIdentity(peerId, peerVersion),
                current.pairingId
            )
        } else {
            current.safetyNumber
                ?: throw IllegalStateException("Responder safety number was not established.")
        }
        if (current.safetyNumber != null && current.safetyNumber != safety) {
            throw IllegalStateException("Pairing safety number changed.")
        }
        return current.copy(
            peerDeviceId = peerId,
            peerName = response.optString("peer_name").ifBlank { "PhoneBond device" },
            peerKeyVersion = peerVersion,
            peerHybridKeysetBase64 = base64(hybrid),
            peerSigningKeysetBase64 = base64(signing),
            safetyNumber = safety
        )
    }

    private suspend fun persistPeer(
        provider: EncryptedDatabaseProvider,
        pending: PendingPairing
    ) {
        val peerId = pending.peerDeviceId ?: throw IllegalStateException("Pairing status has no peer device.")
        val hybrid = pending.peerHybridKeysetBase64
            ?: throw IllegalStateException("Pairing status has no peer encryption key.")
        val signing = pending.peerSigningKeysetBase64
            ?: throw IllegalStateException("Pairing status has no peer signing key.")
        provider.database.pairedDevices().upsert(
            PairedDeviceEntity(
                deviceId = peerId,
                displayName = pending.peerName ?: "PhoneBond device",
                keyVersion = pending.peerKeyVersion
                    ?: throw IllegalStateException("Pairing status has no peer key version."),
                hybridKeysetBase64 = hybrid,
                signingKeysetBase64 = signing,
                safetyNumber = pending.safetyNumber
                    ?: throw IllegalStateException("Pairing status has no safety number."),
                pairedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private fun decodeIdentity(encoded: String): IdentityData {
        val json = JSONObject(String(decodeBase64(encoded), Charsets.UTF_8))
        val deviceId = json.getString("device_id")
        val version = json.getInt("key_version")
        val hybrid = decodeBase64(json.getString("hybrid_keyset"))
        val signing = decodeBase64(json.getString("signing_keyset"))
        return IdentityData(
            deviceId,
            version,
            PhoneBondCrypto.fromPublicKeysets(deviceId, version, hybrid, signing),
            encoded
        )
    }

    private fun PublicDeviceIdentity.encodedIdentity(deviceId: String, keyVersion: Int): String =
        encodeIdentity(deviceId, keyVersion, hybridKeyset, signingKeyset)

    private fun encodeIdentity(
        deviceId: String,
        keyVersion: Int,
        hybridKeyset: ByteArray,
        signingKeyset: ByteArray
    ): String = base64(
        JSONObject()
            .put("device_id", deviceId)
            .put("key_version", keyVersion)
            .put("hybrid_keyset", base64(hybridKeyset))
            .put("signing_keyset", base64(signingKeyset))
            .toString()
            .toByteArray(Charsets.UTF_8)
    )

    private fun authorizedPost(
        provider: EncryptedDatabaseProvider,
        function: String,
        body: JSONObject
    ): JSONObject {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        require(baseUrl.startsWith("https://")) { "Configure an HTTPS Supabase project URL." }
        require(BuildConfig.SUPABASE_ANON_KEY.isNotBlank()) { "Configure the Supabase anon key." }
        val token = SecureDeviceCredentialStore(appContext)
            .getOrCreateDeviceToken(provider.localAead, provider.deviceIdentity.deviceId)
        val request = Request.Builder()
            .url("$baseUrl/functions/v1/$function")
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("x-phonebond-device-token", token)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("$function failed (HTTP ${response.code}).")
            }
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun savePending(pending: PendingPairing, provider: EncryptedDatabaseProvider) {
        val json = JSONObject()
            .put("pairing_id", pending.pairingId)
            .put("role", pending.role.name)
            .put("offer", pending.offer)
            .put("peer_device_id", pending.peerDeviceId)
            .put("peer_name", pending.peerName)
            .put("peer_key_version", pending.peerKeyVersion)
            .put("peer_hybrid", pending.peerHybridKeysetBase64)
            .put("peer_signing", pending.peerSigningKeysetBase64)
            .put("safety_number", pending.safetyNumber)
            .put("expires_at", pending.expiresAtEpochMs)
        val plaintext = json.toString().toByteArray(Charsets.UTF_8)
        val ciphertext = try {
            provider.localAead.encrypt(plaintext, pendingPairingAad(provider.deviceIdentity.deviceId))
        } finally {
            plaintext.fill(0)
        }
        check(
            preferences.edit().putString(
                PENDING_PAIRING,
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            ).commit()
        ) {
            "Could not persist pairing session."
        }
    }

    private fun loadPending(provider: EncryptedDatabaseProvider): PendingPairing? {
        val stored = preferences.getString(PENDING_PAIRING, null) ?: return null
        val ciphertext = Base64.decode(stored, Base64.NO_WRAP)
        val plaintext = provider.localAead.decrypt(
            ciphertext,
            pendingPairingAad(provider.deviceIdentity.deviceId)
        )
        return try {
            decodePending(String(plaintext, Charsets.UTF_8))
        } finally {
            plaintext.fill(0)
        }
    }

    private fun decodePending(value: String): PendingPairing {
        val json = JSONObject(value)
        return PendingPairing(
            pairingId = json.getString("pairing_id"),
            role = PairingRole.valueOf(json.getString("role")),
            offer = json.getString("offer"),
            peerDeviceId = json.optString("peer_device_id").takeIf { it.isNotBlank() && it != "null" },
            peerName = json.optString("peer_name").takeIf { it.isNotBlank() && it != "null" },
            peerKeyVersion = json.optInt("peer_key_version").takeIf { it > 0 },
            peerHybridKeysetBase64 = json.optString("peer_hybrid").takeIf { it.isNotBlank() && it != "null" },
            peerSigningKeysetBase64 = json.optString("peer_signing").takeIf { it.isNotBlank() && it != "null" },
            safetyNumber = json.optString("safety_number").takeIf { it.isNotBlank() && it != "null" },
            expiresAtEpochMs = json.getLong("expires_at")
        )
    }

    private fun clearPending() {
        check(preferences.edit().remove(PENDING_PAIRING).commit()) {
            "Could not clear the completed pairing session."
        }
    }

    private fun pendingPairingAad(deviceId: String): ByteArray =
        "PhoneBond/pending-pairing/v1/$deviceId".toByteArray(Charsets.UTF_8)

    private fun base64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun standardBase64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decodeBase64(value: String): ByteArray =
        if ('-' in value || '_' in value) {
            Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } else {
            Base64.decode(value, Base64.NO_WRAP)
        }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private data class IdentityData(
        val deviceId: String,
        val keyVersion: Int,
        val publicIdentity: PublicDeviceIdentity,
        val encoded: String
    )

    companion object {
        private const val PREFERENCES = "phonebond_pairing"
        private const val PENDING_PAIRING = "pending_pairing"
    }
}
