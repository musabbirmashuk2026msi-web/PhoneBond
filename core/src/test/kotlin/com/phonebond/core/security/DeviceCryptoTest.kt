package com.phonebond.core.security

import java.security.GeneralSecurityException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCryptoTest {
    @Test
    fun signedHybridEnvelopeRoundTripsAndSurvivesWireEncoding() {
        val sender = PhoneBondCrypto.newDeviceIdentity("device-a")
        val recipient = PhoneBondCrypto.newDeviceIdentity("device-b")
        val expected = "private notification content".toByteArray()
        val envelope = AuthenticatedMessageCrypto.seal(
            expected,
            metadata(),
            recipient.publicIdentity,
            sender,
            nowEpochMs = 5_000L
        )
        val replayProtector = ReplayProtector { _, _, _ -> true }

        val plaintext = AuthenticatedMessageCrypto.open(
            EncryptedMessageEnvelope.decode(envelope.encode()),
            sender.publicIdentity,
            recipient,
            nowEpochMs = 5_001L,
            replayProtector = replayProtector
        )

        assertArrayEquals(expected, plaintext)
    }

    @Test
    fun signatureRejectsModifiedCiphertextAndMetadata() {
        val sender = PhoneBondCrypto.newDeviceIdentity("device-a")
        val recipient = PhoneBondCrypto.newDeviceIdentity("device-b")
        val envelope = AuthenticatedMessageCrypto.seal(
            byteArrayOf(1, 2, 3),
            metadata(),
            recipient.publicIdentity,
            sender,
            nowEpochMs = 5_000L
        )
        val replayProtector = ReplayProtector { _, _, _ -> true }

        val tamperedCiphertext = envelope.copy(ciphertext = envelope.ciphertext.copyOf().apply {
            this[0] = (this[0].toInt() xor 1).toByte()
        })
        val tamperedMetadata = envelope.copy(metadata = envelope.metadata.copy(messageId = "message-2"))

        assertThrows(GeneralSecurityException::class.java) {
            AuthenticatedMessageCrypto.open(
                tamperedCiphertext, sender.publicIdentity, recipient, 5_001L, replayProtector
            )
        }
        assertThrows(GeneralSecurityException::class.java) {
            AuthenticatedMessageCrypto.open(
                tamperedMetadata, sender.publicIdentity, recipient, 5_001L, replayProtector
            )
        }
    }

    @Test
    fun expiredMessagesAndReplaysAreRejected() {
        val sender = PhoneBondCrypto.newDeviceIdentity("device-a")
        val recipient = PhoneBondCrypto.newDeviceIdentity("device-b")
        val envelope = AuthenticatedMessageCrypto.seal(
            byteArrayOf(9),
            metadata(),
            recipient.publicIdentity,
            sender,
            nowEpochMs = 5_000L
        )
        val accepted = mutableSetOf<Pair<String, String>>()
        val replayProtector = ReplayProtector { senderId, messageId, _ ->
            accepted.add(senderId to messageId)
        }

        assertThrows(GeneralSecurityException::class.java) {
            AuthenticatedMessageCrypto.open(
                envelope, sender.publicIdentity, recipient, 70_000L, ReplayProtector { _, _, _ -> true }
            )
        }
        assertArrayEquals(
            byteArrayOf(9),
            AuthenticatedMessageCrypto.open(
                envelope, sender.publicIdentity, recipient, 5_001L, replayProtector
            )
        )
        assertThrows(ReplayDetectedException::class.java) {
            AuthenticatedMessageCrypto.open(
                envelope, sender.publicIdentity, recipient, 5_002L, replayProtector
            )
        }
    }

    @Test
    fun publicIdentityFingerprintIsStableAcrossExportAndImport() {
        val identity = PhoneBondCrypto.newDeviceIdentity("device-a")
        val publicIdentity = identity.publicIdentity
        val imported = PhoneBondCrypto.fromPublicKeysets(
            publicIdentity.deviceId,
            publicIdentity.keyVersion,
            publicIdentity.hybridKeyset,
            publicIdentity.signingKeyset
        )

        assertEquals(publicIdentity.safetyFingerprint, imported.safetyFingerprint)
        assertTrue(publicIdentity.safetyFingerprint.length > 64)
    }

    @Test
    fun localAeadBindsCiphertextToAssociatedData() {
        val cipher = LocalDataCipher(PhoneBondCrypto.newLocalAead())
        val ciphertext = cipher.encrypt("local record".toByteArray(), "history-v1".toByteArray())

        assertArrayEquals(
            "local record".toByteArray(),
            cipher.decrypt(ciphertext, "history-v1".toByteArray())
        )
        assertThrows(GeneralSecurityException::class.java) {
            cipher.decrypt(ciphertext, "different-context".toByteArray())
        }
    }

    @Test
    fun stagedKeyRotationRequiresAcknowledgementAndSupportsRollback() {
        val rotation = StagedKeyRotation(
            deviceId = "device-a",
            oldKeyVersion = 1,
            newKeyVersion = 2,
            status = KeyRotationStatus.PREPARING,
            preparedAtEpochMs = 1_000L,
            expiresAtEpochMs = 61_000L
        )

        assertThrows(IllegalArgumentException::class.java) {
            rotation.acknowledge(peerAcknowledged = false, nowEpochMs = 2_000L)
        }
        val acknowledged = rotation.acknowledge(peerAcknowledged = true, nowEpochMs = 2_000L)
        assertEquals(KeyRotationStatus.ACKNOWLEDGED, acknowledged.status)
        assertEquals(
            KeyRotationStatus.COMMITTED,
            acknowledged.commit(nowEpochMs = 3_000L).status
        )
        assertEquals(KeyRotationStatus.ROLLED_BACK, acknowledged.rollback().status)
    }

    private fun metadata() = MessageMetadata(
        messageId = "message-1",
        senderDeviceId = "device-a",
        recipientDeviceId = "device-b",
        issuedAtEpochMs = 5_000L,
        expiresAtEpochMs = 60_000L,
        senderKeyVersion = 1,
        recipientKeyVersion = 1,
        messageType = "notification"
    )
}
