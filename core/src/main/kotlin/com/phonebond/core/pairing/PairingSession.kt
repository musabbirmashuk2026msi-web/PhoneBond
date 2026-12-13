package com.phonebond.core.pairing

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

enum class PairingStatus {
    PENDING,
    CLAIMED,
    CONFIRMED,
    CANCELLED,
    EXPIRED,
    REVOKED
}

data class PairingOffer(
    val protocolVersion: Int,
    val pairingId: String,
    val initiatorDeviceId: String,
    val initiatorPublicIdentityBase64: String,
    val rawTokenBase64Url: String,
    val expiresAtEpochMs: Long
) {
    fun encode(): String =
        "phonebond-pairing-v$protocolVersion|" +
            Base64.getUrlEncoder().withoutPadding().encodeToString(
                buildString {
                    append(pairingId).append('\u0000')
                    append(initiatorDeviceId).append('\u0000')
                    append(initiatorPublicIdentityBase64).append('\u0000')
                    append(rawTokenBase64Url).append('\u0000')
                    append(expiresAtEpochMs)
                }.toByteArray(Charsets.UTF_8)
            )

    companion object {
        fun decode(value: String, nowEpochMs: Long): PairingOffer {
            val prefix = "phonebond-pairing-v"
            require(value.startsWith(prefix)) { "unsupported pairing QR protocol" }
            val version = value.substringAfter(prefix).substringBefore('|').toIntOrNull()
                ?: throw IllegalArgumentException("invalid pairing protocol version")
            require(version == 1) { "unsupported pairing QR protocol version" }
            val encoded = value.substringAfter('|', "")
            require(encoded.isNotBlank()) { "missing pairing QR payload" }
            val fields = String(
                Base64.getUrlDecoder().decode(encoded),
                Charsets.UTF_8
            ).split('\u0000')
            require(fields.size == 5) { "invalid pairing QR payload" }
            val expiresAt = fields[4].toLongOrNull()
                ?: throw IllegalArgumentException("invalid pairing expiry")
            require(expiresAt > nowEpochMs) { "pairing offer has expired" }
            val pairingId = fields[0]
            val initiatorDeviceId = fields[1]
            UUID.fromString(pairingId)
            UUID.fromString(initiatorDeviceId)
            val publicIdentity = fields[2]
            val rawToken = fields[3]
            require(rawToken.length in 43..43) { "invalid pairing token" }
            require(rawToken.matches(Regex("[A-Za-z0-9_-]+"))) { "invalid pairing token" }
            require(publicIdentity.length in 1..8192) { "invalid initiator public identity" }
            return PairingOffer(
                protocolVersion = version,
                pairingId = pairingId,
                initiatorDeviceId = initiatorDeviceId,
                initiatorPublicIdentityBase64 = publicIdentity,
                rawTokenBase64Url = rawToken,
                expiresAtEpochMs = expiresAt
            )
        }
    }
}

data class PairingSession(
    val pairingId: String,
    val initiatorDeviceId: String,
    val initiatorPublicIdentityBase64: String,
    val responderDeviceId: String?,
    val responderPublicIdentityBase64: String?,
    val status: PairingStatus,
    val initiatorConfirmed: Boolean,
    val responderConfirmed: Boolean,
    val expiresAtEpochMs: Long,
    val tokenHash: ByteArray
) {
    override fun equals(other: Any?): Boolean =
        other is PairingSession &&
            pairingId == other.pairingId &&
            tokenHash.contentEquals(other.tokenHash)

    override fun hashCode(): Int = 31 * pairingId.hashCode() + tokenHash.contentHashCode()
}

object PairingToken {
    private const val RANDOM_BYTES = 32

    fun create(): String {
        val random = ByteArray(RANDOM_BYTES)
        SecureRandom().nextBytes(random)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random)
    }

    fun hash(rawToken: String): ByteArray {
        require(rawToken.length == 43) { "invalid pairing token" }
        require(rawToken.matches(Regex("[A-Za-z0-9_-]+"))) { "invalid pairing token" }
        val decoded = Base64.getUrlDecoder().decode(rawToken)
        require(decoded.size == RANDOM_BYTES) { "invalid pairing token" }
        return MessageDigest.getInstance("SHA-256").digest(rawToken.toByteArray(Charsets.US_ASCII))
    }

    fun safetyNumber(
        initiatorIdentity: String,
        responderIdentity: String,
        pairingId: String,
        transcriptTag: String = "PhoneBond pairing v1"
    ): String {
        require(initiatorIdentity.isNotBlank()) { "missing initiator identity" }
        require(responderIdentity.isNotBlank()) { "missing responder identity" }
        require(pairingId.isNotBlank()) { "missing pairing ID" }
        val digest = MessageDigest.getInstance("SHA-256").digest(
            buildString {
                append(transcriptTag).append('\u0000')
                append(pairingId).append('\u0000')
                append(initiatorIdentity).append('\u0000')
                append(responderIdentity)
            }.toByteArray(Charsets.UTF_8)
        )
        val numeric = digest.take(5).fold(0L) { value, byte ->
            (value shl 8) or (byte.toLong() and 0xffL)
        } % 1_000_000_000L
        return numeric.toString().padStart(9, '0').chunked(3).joinToString(" ")
    }
}

class PairingSessionManager(
    private val maximumLifetimeMillis: Long = 10 * 60 * 1_000L,
    private val random: SecureRandom = SecureRandom()
) {
    private val sessions = LinkedHashMap<String, PairingSession>()

    @Synchronized
    fun create(
        initiatorDeviceId: String,
        initiatorPublicIdentityBase64: String,
        nowEpochMs: Long
    ): PairingOffer {
        UUID.fromString(initiatorDeviceId)
        require(initiatorPublicIdentityBase64.isNotBlank()) { "missing initiator public identity" }
        require(initiatorPublicIdentityBase64.length <= 8192) { "initiator public identity too large" }
        require(nowEpochMs >= 0) { "invalid pairing start time" }

        val pairingId = UUID.randomUUID().toString()
        val rawToken = PairingToken.create()
        val expiresAt = nowEpochMs + maximumLifetimeMillis
        require(expiresAt > nowEpochMs) { "pairing expiry overflow" }
        val session = PairingSession(
            pairingId = pairingId,
            initiatorDeviceId = initiatorDeviceId,
            initiatorPublicIdentityBase64 = initiatorPublicIdentityBase64,
            responderDeviceId = null,
            responderPublicIdentityBase64 = null,
            status = PairingStatus.PENDING,
            initiatorConfirmed = false,
            responderConfirmed = false,
            expiresAtEpochMs = expiresAt,
            tokenHash = PairingToken.hash(rawToken)
        )
        sessions[pairingId] = session
        return PairingOffer(
            protocolVersion = 1,
            pairingId = pairingId,
            initiatorDeviceId = initiatorDeviceId,
            initiatorPublicIdentityBase64 = initiatorPublicIdentityBase64,
            rawTokenBase64Url = rawToken,
            expiresAtEpochMs = expiresAt
        )
    }

    @Synchronized
    fun claim(
        offer: PairingOffer,
        responderDeviceId: String,
        responderPublicIdentityBase64: String,
        nowEpochMs: Long
    ): PairingSession {
        UUID.fromString(responderDeviceId)
        require(responderPublicIdentityBase64.isNotBlank()) { "missing responder public identity" }
        require(responderPublicIdentityBase64.length <= 8192) { "responder public identity too large" }

        val session = sessions[offer.pairingId]
            ?: throw IllegalStateException("pairing session not found")
        expireIfNeeded(session, nowEpochMs)
        val current = sessions[session.pairingId]!!
        if (current.status != PairingStatus.PENDING) {
            throw IllegalStateException("pairing token is no longer available")
        }
        if (!PairingToken.hash(offer.rawTokenBase64Url).contentEquals(current.tokenHash)) {
            throw IllegalArgumentException("pairing token mismatch")
        }
        if (offer.initiatorDeviceId != current.initiatorDeviceId) {
            throw IllegalArgumentException("initiator identity mismatch")
        }
        if (offer.initiatorPublicIdentityBase64 != current.initiatorPublicIdentityBase64) {
            throw IllegalArgumentException("initiator public identity mismatch")
        }

        val claimed = current.copy(
            responderDeviceId = responderDeviceId,
            responderPublicIdentityBase64 = responderPublicIdentityBase64,
            status = PairingStatus.CLAIMED
        )
        sessions[session.pairingId] = claimed
        return claimed
    }

    @Synchronized
    fun confirm(
        pairingId: String,
        deviceId: String,
        nowEpochMs: Long
    ): PairingSession {
        val session = sessions[pairingId] ?: throw IllegalStateException("pairing session not found")
        expireIfNeeded(session, nowEpochMs)
        val current = sessions[pairingId]!!
        require(current.status != PairingStatus.CANCELLED && current.status != PairingStatus.REVOKED) {
            "pairing is no longer active"
        }
        val confirmed = when (deviceId) {
            current.initiatorDeviceId -> current.copy(initiatorConfirmed = true)
            current.responderDeviceId -> current.copy(responderConfirmed = true)
            else -> throw IllegalArgumentException("device is not a participant")
        }
        val finalState = if (confirmed.initiatorConfirmed && confirmed.responderConfirmed) {
            confirmed.copy(status = PairingStatus.CONFIRMED)
        } else {
            confirmed.copy(status = PairingStatus.CLAIMED)
        }
        sessions[pairingId] = finalState
        return finalState
    }

    @Synchronized
    fun cancel(pairingId: String, deviceId: String, nowEpochMs: Long): PairingSession {
        val session = sessions[pairingId] ?: throw IllegalStateException("pairing session not found")
        require(
            deviceId == session.initiatorDeviceId || deviceId == session.responderDeviceId
        ) { "device is not a participant" }
        expireIfNeeded(session, nowEpochMs)
        val current = sessions[pairingId]!!
        val cancelled = current.copy(status = PairingStatus.CANCELLED)
        sessions[pairingId] = cancelled
        return cancelled
    }

    @Synchronized
    fun revoke(pairingId: String, deviceId: String, nowEpochMs: Long): PairingSession {
        val session = sessions[pairingId] ?: throw IllegalStateException("pairing session not found")
        require(
            deviceId == session.initiatorDeviceId || deviceId == session.responderDeviceId
        ) { "device is not a participant" }
        expireIfNeeded(session, nowEpochMs)
        val revoked = sessions[pairingId]!!.copy(status = PairingStatus.REVOKED)
        sessions[pairingId] = revoked
        return revoked
    }

    @Synchronized
    fun status(pairingId: String, nowEpochMs: Long): PairingSession {
        val session = sessions[pairingId] ?: throw IllegalStateException("pairing session not found")
        expireIfNeeded(session, nowEpochMs)
        return sessions[pairingId]!!
    }

    @Synchronized
    fun removeExpired(nowEpochMs: Long) {
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.expiresAtEpochMs <= nowEpochMs &&
                entry.value.status != PairingStatus.CONFIRMED &&
                entry.value.status != PairingStatus.REVOKED
            ) {
                iterator.remove()
            }
        }
    }

    private fun expireIfNeeded(session: PairingSession, nowEpochMs: Long) {
        if (session.expiresAtEpochMs <= nowEpochMs &&
            session.status != PairingStatus.CONFIRMED &&
            session.status != PairingStatus.REVOKED
        ) {
            sessions[session.pairingId] = session.copy(status = PairingStatus.EXPIRED)
        }
    }
}
