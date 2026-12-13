package com.phonebond.core.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpDetectorTest {
    @Test fun detectsStandardSixDigitBankingOtp() {
        val result = OtpDetector.detect("Your OTP", "Use verification code 847291 to continue.", OtpDetectionConfig())
        assertTrue(result.isOtp)
        assertEquals("847291", result.code)
    }

    @Test fun rejectsDeliveryTrackingNumberWithoutOtpContext() {
        val result = OtpDetector.detect("Package update", "Package #738291 is out for delivery.", OtpDetectionConfig())
        assertFalse(result.isOtp)
    }

    @Test fun ignoresCurrencyAmountAndExtractsOtp() {
        val result = OtpDetector.detect("Transaction", "Approve BDT 12500 purchase using OTP 847291", OtpDetectionConfig())
        assertTrue(result.isOtp)
        assertEquals("847291", result.code)
    }
}
