package com.phonebond.core.pairing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingSessionTest {
    @Test
    fun offerRoundTripsAndTokenIsSingleUse() {
        val manager = PairingSessionManager()
        val offer = manager.create("00000000-0000-4000-8000-000000000001", "identity-a", 10_000L)
        val decoded = PairingOffer.decode(offer.encode(), 10_001L)
        val claimed = manager.claim(
            decoded,
            "00000000-0000-4000-8000-000000000002",
            "identity-b",
            10_001L
        )

        assertEquals(PairingStatus.CLAIMED, claimed.status)
        assertThrows(IllegalStateException::class.java) {
            manager.claim(
                decoded,
                "00000000-0000-4000-8000-000000000003",
                "identity-c",
                10_002L
            )
        }
    }

    @Test
    fun bothConfirmationsActivateSession() {
        val manager = PairingSessionManager()
        val offer = manager.create("00000000-0000-4000-8000-000000000001", "identity-a", 10_000L)
        manager.claim(
            offer,
            "00000000-0000-4000-8000-000000000002",
            "identity-b",
            10_001L
        )

        val initiatorConfirm = manager.confirm(
            offer.pairingId,
            "00000000-0000-4000-8000-000000000001",
            10_002L
        )
        assertEquals(PairingStatus.CLAIMED, initiatorConfirm.status)
        val confirmed = manager.confirm(
            offer.pairingId,
            "00000000-0000-4000-8000-000000000002",
            10_003L
        )
        assertEquals(PairingStatus.CONFIRMED, confirmed.status)
    }

    @Test
    fun expiryCancellationAndRevocationChangeState() {
        val manager = PairingSessionManager(maximumLifetimeMillis = 1_000L)
        val offer = manager.create("00000000-0000-4000-8000-000000000001", "identity-a", 10_000L)

        assertEquals(PairingStatus.EXPIRED, manager.status(offer.pairingId, 11_001L).status)

        val offer2 = manager.create("00000000-0000-4000-8000-000000000001", "identity-a", 20_000L)
        assertEquals(
            PairingStatus.CANCELLED,
            manager.cancel(
                offer2.pairingId,
                "00000000-0000-4000-8000-000000000001",
                20_001L
            ).status
        )

        val offer3 = manager.create("00000000-0000-4000-8000-000000000001", "identity-a", 30_000L)
        assertEquals(
            PairingStatus.REVOKED,
            manager.revoke(
                offer3.pairingId,
                "00000000-0000-4000-8000-000000000001",
                30_001L
            ).status
        )
    }

    @Test
    fun tokenHashIsFixedLengthAndSafetyNumberStable() {
        val token = PairingToken.create()
        val hash = PairingToken.hash(token)

        assertEquals(32, hash.size)
        assertEquals(
            PairingToken.safetyNumber("identity-a", "identity-b", "pairing-id"),
            PairingToken.safetyNumber("identity-a", "identity-b", "pairing-id")
        )
        assertTrue(PairingToken.safetyNumber("identity-a", "identity-b", "pairing-id").matches(
            Regex("\\d{3} \\d{3} \\d{3}")
        ))
    }

    @Test
    fun wrongTokenCannotClaim() {
        val manager = PairingSessionManager()
        val offer = manager.create("00000000-0000-4000-8000-000000000001", "identity-a", 10_000L)
        val wrong = offer.copy(rawTokenBase64Url = PairingToken.create())

        assertThrows(IllegalArgumentException::class.java) {
            manager.claim(
                wrong,
                "00000000-0000-4000-8000-000000000002",
                "identity-b",
                10_001L
            )
        }
    }
}
