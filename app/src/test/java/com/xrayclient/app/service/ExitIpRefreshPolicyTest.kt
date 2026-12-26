package com.xrayclient.app.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ExitIpRefreshPolicyTest {

    @Test
    fun successfulLookupSchedulesNextRefreshAndResetsFastRetries() {
        val policy = ExitIpRefreshPolicy(300_000L, 5_000L, maxImmediateAttempts = 3)
        assertEquals(300_000L, policy.nextDelayMs(success = true))
        assertEquals(5_000L, policy.nextDelayMs(success = false))
        assertEquals(5_000L, policy.nextDelayMs(success = false))
        assertEquals(300_000L, policy.nextDelayMs(success = true))
        assertEquals(5_000L, policy.nextDelayMs(success = false))
    }

    @Test
    fun timeoutsUseFastRetryBudgetThenKeepCheckingEveryRefreshInterval() {
        val policy = ExitIpRefreshPolicy(300_000L, 5_000L, maxImmediateAttempts = 3)
        assertEquals(5_000L, policy.nextDelayMs(success = false))
        assertEquals(5_000L, policy.nextDelayMs(success = false))
        assertEquals(300_000L, policy.nextDelayMs(success = false))
        assertEquals(5_000L, policy.nextDelayMs(success = false))
        assertEquals(5_000L, policy.nextDelayMs(success = false))
        assertEquals(300_000L, policy.nextDelayMs(success = false))
    }

    @Test
    fun everySuccessfulAddressRefreshUsesSamePeriod() {
        val policy = ExitIpRefreshPolicy(300_000L, 5_000L, maxImmediateAttempts = 4)
        repeat(4) { assertEquals(300_000L, policy.nextDelayMs(success = true)) }
    }
}
