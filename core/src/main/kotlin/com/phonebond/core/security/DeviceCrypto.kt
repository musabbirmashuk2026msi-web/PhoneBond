package com.phonebond.core.security

import com.google.crypto.tink.Aead
import com.google.crypto.tink.BinaryKeysetWriter
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.aead.AeadKeyTemplates
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.hybrid.HybridKeyTemplates
import com.google.crypto.tink.signature.SignatureConfig
import com.google.crypto.tink.signature.SignatureKeyTemplates
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.nio.charset.StandardCharsets

private const val MAX_MESSAGE_BYTES = 1_048_576
private const val MAX_ENVELOPE_BYTES = MAX_MESSAGE_BYTES + 16_384
private const val MAX_PUBLIC_KEYSET_BYTES = 16_384
private const val MAX_SIGNATURE_BYTES = 1_024
private const val MAX_TEXT_BYTES = 256
private const val MAX_MESSAGE_LIFETIME_MS = 24 * 60 * 60 * 1_000L
private const val ALLOWED_CLOCK_SKEW_MS = 2 * 60 * 1_000L
private const val PROTOCOL_VERSION = 1
private const val ENVELOPE_MAGIC = 0x50424E44
private val SIGNATURE_DOMAIN = "PhoneBond/message/v1".toByteArray(StandardCharsets.UTF_8)

object PhoneBondCrypto {
    @Volatile
    private var registered = false

    @Synchronized
    fun register() {
        if (registered) return
        HybridConfig.register()
        SignatureConfig.register()
        registered = true
    }

    fun newLocalAead(): Aead {
        register()
        return KeysetHandle.generateNew(AeadKeyTemplates.AES256_GCM).getPrimitive(Aead::class.java)
    }

    fun newDeviceIdentity(deviceId: String, keyVersion: Int = 1): DeviceIdentity {
        register()
        validateIdentifier(deviceId, "deviceId")
        require(keyVersion > 0) { "keyVersion must be positive" }
        val encryptionKeys = KeysetHandle.generateNew(
            HybridKeyTemplates.ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM
        )
        val signingKeys = KeysetHandle.generateNew(SignatureKeyTemplates.ECDSA_P256)
        return DeviceIdentity.fromKeysets(deviceId, keyVersion, encryptionKeys, signingKeys)
    }

    fun fromPublicKeysets(
        deviceId: String,
        keyVersion: Int,
        hybridKeyset: ByteArray,
        signingKeyset: ByteArray
    ): PublicDeviceIdentity {
        register()
        validateIdentifier(deviceId, "deviceId")
        require(keyVersion > 0) { "keyVersion must be positive" }
        require(hybridKeyset.size in 1..MAX_PUBLIC_KEYSET_BYTES) { "invalid encryption keyset size" }
        require(signingKeyset.size in 1..MAX_PUBLIC_KEYSET_BYTES) { "invalid signing keyset size" }
        val hybridHandle = KeysetHandle.readNoSecret(hybridKeyset)
        val signingHandle = KeysetHandle.readNoSecret(signingKeyset)
        hybridHandle.getPrimitive(HybridEncrypt::class.java)
        signingHandle.getPrimitive(PublicKeyVerify::class.java)
        return PublicDeviceIdentity(deviceId, keyVersion, hybridKeyset, signingKeyset)
    }

    internal fun serializePublicKeyset(handle: KeysetHandle): ByteArray {
        val output = ByteArrayOutputStream()
        handle.getPublicKeysetHandle().writeNoSecret(BinaryKeysetWriter.withOutputStream(output))
        return output.toByteArray()
    }

    internal fun validateIdentifier(value: String, name: String) {
        require(value.isNotBlank()) { "$name must not be blank" }
        require(value.toByteArray(StandardCharsets.UTF_8).size <= MAX_TEXT_BYTES) {
            "$name is too long"
        }
    }
}

class DeviceIdentity private constructor(
    val deviceId: String,
    val keyVersion: Int,
    private val encryptionKeyset: KeysetHandle,
    private val signingKeyset: KeysetHandle
) {
    val publicIdentity: PublicDeviceIdentity by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PhoneBondCrypto.fromPublicKeysets(
            deviceId,
            keyVersion,
            PhoneBondCrypto.serializePublicKeyset(encryptionKeyset),
            PhoneBondCrypto.serializePublicKeyset(signingKeyset)
        )
    }

    internal fun hybridDecryptor(): HybridDecrypt = encryptionKeyset.getPrimitive(HybridDecrypt::class.java)
    internal fun signer(): PublicKeySign = signingKeyset.getPrimitive(PublicKeySign::class.java)

    companion object {
        fun fromKeysets(
            deviceId: String,
            keyVersion: Int,
            encryptionKeyset: KeysetHandle,
            signingKeyset: KeysetHandle
        ): DeviceIdentity {
            PhoneBondCrypto.register()
            PhoneBondCrypto.validateIdentifier(deviceId, "deviceId")
            require(keyVersion > 0) { "keyVersion must be positive" }
            encryptionKeyset.getPrimitive(HybridDecrypt::class.java)
            signingKeyset.getPrimitive(PublicKeySign::class.java)
            return DeviceIdentity(deviceId, keyVersion, encryptionKeyset, signingKeyset)
        }
    }
}

class PublicDeviceIdentity internal constructor(
    val deviceId: String,
    val keyVersion: Int,
    hybridKeyset: ByteArray,
    signingKeyset: ByteArray
) {
    private val encryptionKeysetBytes = hybridKeyset.copyOf()
    private val signingKeysetBytes = signingKeyset.copyOf()

    val hybridKeyset: ByteArray
        get() = encryptionKeysetBytes.copyOf()
    val signingKeyset: ByteArray
        get() = signingKeysetBytes.copyOf()

    val safetyFingerprint: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalIdentity())
        digest.joinToString("") { "%02X".format(it) }.chunked(4).joinToString(" ")
    }

    internal fun hybridEncryptor(): HybridEncrypt =
        KeysetHandle.readNoSecret(encryptionKeysetBytes).getPrimitive(HybridEncrypt::class.java)

    internal fun verifier(): PublicKeyVerify =
        KeysetHandle.readNoSecret(signingKeysetBytes).getPrimitive(PublicKeyVerify::class.java)

    private fun canonicalIdentity(): ByteArray = encode {
        writeField(deviceId)
        writeInt(keyVersion)
        writeBytes(encryptionKeysetBytes)
        writeBytes(signingKeysetBytes)
    }
}

data class MessageMetadata(
    val messageId: String,
    val senderDeviceId: String,
    val recipientDeviceId: String,
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val senderKeyVersion: Int,
    val recipientKeyVersion: Int,
    val messageType: String,
    val protocolVersion: Int = PROTOCOL_VERSION
) {
    fun encode(): ByteArray = encode {
        validate()
        writeInt(protocolVersion)
        writeField(messageId)
        writeField(senderDeviceId)
        writeField(recipientDeviceId)
        writeLong(issuedAtEpochMs)
        writeLong(expiresAtEpochMs)
        writeInt(senderKeyVersion)
        writeInt(recipientKeyVersion)
        writeField(messageType)
    }

    internal fun validateAt(nowEpochMs: Long) {
        require(nowEpochMs >= 0) { "nowEpochMs must be non-negative" }
        validate()
        if (issuedAtEpochMs > nowEpochMs &&
            issuedAtEpochMs - nowEpochMs > ALLOWED_CLOCK_SKEW_MS
        ) {
            throw GeneralSecurityException("message issued too far in the future")
        }
        if (expiresAtEpochMs <= nowEpochMs) {
            throw GeneralSecurityException("message has expired")
        }
    }

    private fun validate() {
        require(protocolVersion == PROTOCOL_VERSION) { "unsupported message protocol" }
        PhoneBondCrypto.validateIdentifier(messageId, "messageId")
        PhoneBondCrypto.validateIdentifier(senderDeviceId, "senderDeviceId")
        PhoneBondCrypto.validateIdentifier(recipientDeviceId, "recipientDeviceId")
        PhoneBondCrypto.validateIdentifier(messageType, "messageType")
        require(issuedAtEpochMs >= 0) { "issuedAtEpochMs must be non-negative" }
        require(expiresAtEpochMs > issuedAtEpochMs) { "message expiry must follow issue time" }
        require(expiresAtEpochMs - issuedAtEpochMs <= MAX_MESSAGE_LIFETIME_MS) {
            "message lifetime exceeds the maximum"
        }
        require(senderKeyVersion > 0 && recipientKeyVersion > 0) {
            "key versions must be positive"
        }
    }

    companion object {
        fun decode(bytes: ByteArray): MessageMetadata = read(bytes) {
            val version = readInt()
            val messageId = readField()
            val senderDeviceId = readField()
            val recipientDeviceId = readField()
            val issuedAt = readLong()
            val expiresAt = readLong()
            val senderKeyVersion = readInt()
            val recipientKeyVersion = readInt()
            val messageType = readField()
            MessageMetadata(
                messageId = messageId,
                senderDeviceId = senderDeviceId,
                recipientDeviceId = recipientDeviceId,
                issuedAtEpochMs = issuedAt,
                expiresAtEpochMs = expiresAt,
                senderKeyVersion = senderKeyVersion,
                recipientKeyVersion = recipientKeyVersion,
                messageType = messageType,
                protocolVersion = version
            ).also { it.validate() }
        }
    }
}

data class EncryptedMessageEnvelope(
    val metadata: MessageMetadata,
    val ciphertext: ByteArray,
    val signature: ByteArray
) {
    fun encode(): ByteArray {
        metadata.encode()
        require(ciphertext.size in 1..(MAX_MESSAGE_BYTES + 4_096)) { "invalid ciphertext size" }
        require(signature.size in 1..MAX_SIGNATURE_BYTES) { "invalid signature size" }
        return encode {
            writeInt(ENVELOPE_MAGIC)
            writeBytes(metadata.encode())
            writeBytes(ciphertext)
            writeBytes(signature)
        }.also {
            require(it.size <= MAX_ENVELOPE_BYTES) { "envelope exceeds the maximum size" }
        }
    }

    companion object {
        fun decode(bytes: ByteArray): EncryptedMessageEnvelope {
            require(bytes.size in 1..MAX_ENVELOPE_BYTES) { "invalid envelope size" }
            return read(bytes) {
                if (readInt() != ENVELOPE_MAGIC) throw IOException("invalid envelope header")
                val metadata = MessageMetadata.decode(readBytes(MAX_TEXT_BYTES * 8 + 64))
                val ciphertext = readBytes(MAX_MESSAGE_BYTES + 4_096)
                val signature = readBytes(MAX_SIGNATURE_BYTES)
                if (available() != 0) throw IOException("trailing envelope data")
                EncryptedMessageEnvelope(metadata, ciphertext, signature).also {
                    it.encode()
                }
            }
        }
    }
}

enum class KeyRotationStatus {
    PREPARING,
    ACKNOWLEDGED,
    COMMITTED,
    ROLLED_BACK
}

data class StagedKeyRotation(
    val deviceId: String,
    val oldKeyVersion: Int,
    val newKeyVersion: Int,
    val status: KeyRotationStatus,
    val preparedAtEpochMs: Long,
    val expiresAtEpochMs: Long
) {
    init {
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
        require(newKeyVersion == oldKeyVersion + 1) { "key versions must advance by one" }
        require(expiresAtEpochMs > preparedAtEpochMs) { "rotation expiry must follow preparation" }
    }

    fun acknowledge(peerAcknowledged: Boolean, nowEpochMs: Long): StagedKeyRotation {
        require(status == KeyRotationStatus.PREPARING) { "only preparing rotations can be acknowledged" }
        require(nowEpochMs <= expiresAtEpochMs) { "key rotation acknowledgement has expired" }
        require(peerAcknowledged) { "peer acknowledgement is required" }
        return copy(status = KeyRotationStatus.ACKNOWLEDGED)
    }

    fun commit(nowEpochMs: Long): StagedKeyRotation {
        require(status == KeyRotationStatus.ACKNOWLEDGED) { "peer acknowledgement is required" }
        require(nowEpochMs <= expiresAtEpochMs) { "key rotation has expired" }
        return copy(status = KeyRotationStatus.COMMITTED)
    }

    fun rollback(): StagedKeyRotation =
        copy(status = KeyRotationStatus.ROLLED_BACK)
}

fun interface ReplayProtector {
    /** Atomically records a new sender/message pair and returns false if it was already accepted. */
    fun markIfNew(senderDeviceId: String, messageId: String, expiresAtEpochMs: Long): Boolean
}

class ReplayDetectedException : GeneralSecurityException("message has already been accepted")

object AuthenticatedMessageCrypto {
    fun seal(
        plaintext: ByteArray,
        metadata: MessageMetadata,
        recipient: PublicDeviceIdentity,
        sender: DeviceIdentity,
        nowEpochMs: Long
    ): EncryptedMessageEnvelope {
        require(plaintext.size <= MAX_MESSAGE_BYTES) { "message exceeds the maximum size" }
        metadata.validateAt(nowEpochMs)
        require(metadata.senderDeviceId == sender.deviceId) { "sender identity mismatch" }
        require(metadata.recipientDeviceId == recipient.deviceId) { "recipient identity mismatch" }
        require(metadata.senderKeyVersion == sender.keyVersion) { "sender key version mismatch" }
        require(metadata.recipientKeyVersion == recipient.keyVersion) { "recipient key version mismatch" }

        val aad = metadata.encode()
        val ciphertext = recipient.hybridEncryptor().encrypt(plaintext, aad)
        val signature = sender.signer().sign(signatureInput(aad, ciphertext))
        return EncryptedMessageEnvelope(metadata, ciphertext, signature)
    }

    fun open(
        envelope: EncryptedMessageEnvelope,
        expectedSender: PublicDeviceIdentity,
        recipient: DeviceIdentity,
        nowEpochMs: Long,
        replayProtector: ReplayProtector
    ): ByteArray {
        val metadata = envelope.metadata
        metadata.validateAt(nowEpochMs)
        require(metadata.senderDeviceId == expectedSender.deviceId) { "sender identity mismatch" }
        require(metadata.recipientDeviceId == recipient.deviceId) { "recipient identity mismatch" }
        require(metadata.senderKeyVersion == expectedSender.keyVersion) { "sender key version mismatch" }
        require(metadata.recipientKeyVersion == recipient.keyVersion) { "recipient key version mismatch" }
        require(envelope.ciphertext.size in 1..(MAX_MESSAGE_BYTES + 4_096)) {
            "invalid ciphertext size"
        }
        require(envelope.signature.size in 1..MAX_SIGNATURE_BYTES) { "invalid signature size" }

        val aad = metadata.encode()
        expectedSender.verifier().verify(envelope.signature, signatureInput(aad, envelope.ciphertext))
        val plaintext = recipient.hybridDecryptor().decrypt(envelope.ciphertext, aad)
        if (plaintext.size > MAX_MESSAGE_BYTES) {
            plaintext.fill(0)
            throw GeneralSecurityException("decrypted message exceeds the maximum size")
        }
        if (!replayProtector.markIfNew(
                metadata.senderDeviceId,
                metadata.messageId,
                metadata.expiresAtEpochMs
            )
        ) {
            plaintext.fill(0)
            throw ReplayDetectedException()
        }
        return plaintext
    }

    private fun signatureInput(metadata: ByteArray, ciphertext: ByteArray): ByteArray = encode {
        writeBytes(SIGNATURE_DOMAIN)
        writeBytes(metadata)
        writeBytes(ciphertext)
    }
}

class LocalDataCipher(private val aead: Aead) {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.encrypt(plaintext, associatedData)

    fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.decrypt(ciphertext, associatedData)
}

private inline fun encode(block: DataOutputStream.() -> Unit): ByteArray {
    val output = ByteArrayOutputStream()
    DataOutputStream(output).use(block)
    return output.toByteArray()
}

private inline fun <T> read(bytes: ByteArray, block: DataInputStream.() -> T): T {
    val input = DataInputStream(ByteArrayInputStream(bytes))
    val result = input.use(block)
    if (input.available() != 0) throw IOException("trailing encoded data")
    return result
}

private fun DataOutputStream.writeField(value: String) {
    val bytes = value.toByteArray(StandardCharsets.UTF_8)
    require(bytes.size in 1..MAX_TEXT_BYTES) { "encoded field size is invalid" }
    writeBytes(bytes)
}

private fun DataOutputStream.writeBytes(bytes: ByteArray) {
    writeInt(bytes.size)
    write(bytes)
}

private fun DataInputStream.readField(): String {
    val bytes = readBytes(MAX_TEXT_BYTES)
    require(bytes.isNotEmpty()) { "encoded field must not be empty" }
    return String(bytes, StandardCharsets.UTF_8)
}

private fun DataInputStream.readBytes(maximumSize: Int): ByteArray {
    val size = readInt()
    if (size !in 1..maximumSize) throw IOException("encoded field size is invalid")
    val bytes = ByteArray(size)
    readFully(bytes)
    return bytes
}
