package com.xrayclient.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the handover FSM (tasks.md T004/T010/T015).
 * Red until NetworkHandoverCoordinator is implemented (T005/T011/T016).
 */
class NetworkHandoverCoordinatorTest {

    private class Harness {
        val coordinator = NetworkHandoverCoordinator()
        var now = 0L
        val log = mutableListOf<HandoverCommand>()

        fun begin(session: Long = SESSION, selected: PhysicalNetwork? = null): List<HandoverCommand> =
            coordinator.beginUserSession(session, now, selected).also { log += it }
        fun snap(selected: PhysicalNetwork?, session: Long = SESSION): List<HandoverCommand> =
            coordinator.onSnapshot(session, now, NetworkSnapshot(selected)).also { log += it }
        fun timer(id: Long, session: Long = SESSION): List<HandoverCommand> =
            coordinator.onTimer(session, id, now).also { log += it }
        fun finished(id: Long, outcome: AttemptOutcome, session: Long = SESSION): List<HandoverCommand> =
            coordinator.onAttemptFinished(session, id, outcome, now).also { log += it }
        fun external(selected: PhysicalNetwork?, session: Long = SESSION): List<HandoverCommand> =
            coordinator.onTunnelEstablishedExternally(session, now, selected).also { log += it }
        fun end(session: Long = SESSION): List<HandoverCommand> =
            coordinator.endSession(session).also { log += it }

        val isRecoveryInProgress: Boolean get() = coordinator.isRecoveryInProgress
        val failedAttempts: Int get() = coordinator.failedAttempts
        val baselineToken: Long? get() = coordinator.baselineToken
        val targetToken: Long? get() = coordinator.targetToken
    }

    private fun wifi(token: Long = WIFI, internet: Boolean = true, validated: Boolean = true) =
        PhysicalNetwork(token, setOf(PhysicalTransport.WIFI), internet, validated)
    private fun cell(token: Long = CELL, internet: Boolean = true, validated: Boolean = true) =
        PhysicalNetwork(token, setOf(PhysicalTransport.CELLULAR), internet, validated)
    private fun eth(token: Long = ETH) =
        PhysicalNetwork(token, setOf(PhysicalTransport.ETHERNET), true, true)

    private companion object {
        const val SESSION = 1L
        const val SESSION2 = 2L
        const val WIFI = 100L
        const val CELL = 200L
        const val ETH = 300L
    }

    // T004 / US1: baseline acquisition and the first automatic start.

    @Test
    fun firstUsableNetworkBecomesBaselineWithoutRestart() {
        val h = Harness()
        h.begin()
        assertEquals(emptyList<HandoverCommand>(), h.snap(wifi()))
        assertEquals(WIFI, h.baselineToken)
        assertFalse(h.isRecoveryInProgress)
    }

    @Test
    fun baselineSetAtSessionStartNeedsNoSnapshotRestart() {
        val h = Harness()
        h.begin(selected = wifi())
        assertEquals(WIFI, h.baselineToken)
        assertEquals(emptyList<HandoverCommand>(), h.snap(wifi()))
    }

    @Test
    fun distinctUsableTargetStartsExactlyOneAutomaticAtDebounceBoundary() {
        val h = Harness()
        h.begin(selected = wifi())
        assertEquals(listOf(HandoverCommand.Schedule(SESSION, 1L, 300L)), h.snap(cell()))
        h.now = 299L
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L))
        assertTrue(h.isRecoveryInProgress)
        h.now = 300L
        assertEquals(
            listOf(HandoverCommand.StartAutomatic(SESSION, 1L, CELL, 0)),
            h.timer(1L),
        )
        assertEquals(CELL, h.targetToken)
        assertEquals(WIFI, h.baselineToken)
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L))
        assertEquals(emptyList<HandoverCommand>(), h.timer(999L))
    }

    @Test
    fun unvalidatedTargetIsStillACandidate() {
        val h = Harness()
        h.begin(selected = wifi())
        assertEquals(1, h.snap(cell(validated = false)).size)
        h.now = 300L
        assertEquals(
            listOf(HandoverCommand.StartAutomatic(SESSION, 1L, CELL, 0)),
            h.timer(1L),
        )
    }

    @Test
    fun unusableNetworksAreNeverCandidates() {
        val h = Harness()
        h.begin(selected = wifi())
        assertEquals(emptyList<HandoverCommand>(), h.snap(cell(internet = false)))
        assertEquals(
            emptyList<HandoverCommand>(),
            h.snap(PhysicalNetwork(ETH, emptySet(), true, true)),
        )
        assertFalse(h.isRecoveryInProgress)
    }

    @Test
    fun firstUsableWithoutBaselineBecomesBaselineOnly() {
        val h = Harness()
        h.begin()
        assertEquals(emptyList<HandoverCommand>(), h.snap(cell()))
        assertEquals(CELL, h.baselineToken)
        assertFalse(h.isRecoveryInProgress)
    }

    // T010 / US2: window stability, cancellation, session and request invalidation.

    @Test
    fun metadataChangesOfSameTargetDoNotExtendWindow() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 100L
        assertEquals(emptyList<HandoverCommand>(), h.snap(cell(validated = false)))
        h.now = 299L
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L))
        h.now = 300L
        assertEquals(1, h.timer(1L).size)
    }

    @Test
    fun rapidTargetChangesCollapseToOneStart() {
        val h = Harness()
        h.begin(selected = wifi())
        assertEquals(listOf(HandoverCommand.Schedule(SESSION, 1L, 300L)), h.snap(cell()))
        h.now = 50L
        assertEquals(
            listOf(
                HandoverCommand.CancelTimer(SESSION),
                HandoverCommand.Schedule(SESSION, 2L, 350L),
            ),
            h.snap(eth()),
        )
        h.now = 300L
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L))
        h.now = 349L
        assertEquals(emptyList<HandoverCommand>(), h.timer(2L))
        h.now = 350L
        assertEquals(
            listOf(HandoverCommand.StartAutomatic(SESSION, 1L, ETH, 0)),
            h.timer(2L),
        )
    }

    @Test
    fun targetLossCancelsPendingTimer() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        assertEquals(listOf(HandoverCommand.CancelTimer(SESSION)), h.snap(null))
        assertFalse(h.isRecoveryInProgress)
        h.now = 300L
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L))
    }

    @Test
    fun selectionReturningToBaselineCancelsTimer() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        assertEquals(listOf(HandoverCommand.CancelTimer(SESSION)), h.snap(wifi()))
        assertFalse(h.isRecoveryInProgress)
    }

    @Test
    fun endSessionCancelsPendingAndIgnoresLateEvents() {
        val h = Harness()
        h.begin()
        h.snap(wifi())
        h.snap(cell())
        assertEquals(listOf(HandoverCommand.CancelTimer(SESSION)), h.end())
        h.now = 300L
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L))
        assertEquals(emptyList<HandoverCommand>(), h.snap(cell()))
        h.begin(SESSION2, wifi())
        assertEquals(1, h.snap(cell(), SESSION2).size)
    }

    @Test
    fun newSessionReplacesInFlightRequestAndStaleSuccessIsIgnored() {
        val h = Harness()
        h.begin()
        h.snap(wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.now = 350L
        val cleanup = h.begin(SESSION2, wifi())
        assertTrue(
            cleanup.any { it is HandoverCommand.CancelActive && it.sessionId == SESSION && it.requestId == 1L },
        )
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.SUCCEEDED, SESSION))
        assertEquals(emptyList<HandoverCommand>(), h.timer(1L, SESSION))
        assertEquals(WIFI, h.baselineToken)
    }

    @Test
    fun staleAndUnknownRequestOutcomesAreNoOps() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.SUCCEEDED))
        assertEquals(CELL, h.baselineToken)
        assertEquals(0, h.failedAttempts)
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.FAILED))
        assertEquals(emptyList<HandoverCommand>(), h.finished(777L, AttemptOutcome.FAILED))
        assertEquals(emptyList<HandoverCommand>(), h.finished(777L, AttemptOutcome.SUCCEEDED))
        assertEquals(0, h.failedAttempts)
    }

    @Test
    fun newTargetDuringInFlightCancelsWithoutCountingError() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.now = 350L
        assertEquals(
            listOf(
                HandoverCommand.CancelActive(SESSION, 1L, "target-changed"),
                HandoverCommand.Schedule(SESSION, 2L, 650L),
            ),
            h.snap(eth()),
        )
        assertEquals(0, h.failedAttempts)
        h.now = 650L
        assertEquals(
            listOf(HandoverCommand.StartAutomatic(SESSION, 2L, ETH, 0)),
            h.timer(2L),
        )
    }

    // T015 / US3: retry budget, exact backoff boundaries, exhaustion.

    @Test
    fun failedAttemptsFollowExactBackoffBoundariesAndExhaustAfterFour() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 1L, CELL, 0)), h.timer(1L))
        assertEquals(
            listOf(HandoverCommand.Schedule(SESSION, 2L, 1300L)),
            h.finished(1L, AttemptOutcome.FAILED),
        )
        assertEquals(1, h.failedAttempts)
        h.now = 1299L
        assertEquals(emptyList<HandoverCommand>(), h.timer(2L))
        h.now = 1300L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 2L, CELL, 1)), h.timer(2L))
        assertEquals(
            listOf(HandoverCommand.Schedule(SESSION, 3L, 3300L)),
            h.finished(2L, AttemptOutcome.FAILED),
        )
        assertEquals(2, h.failedAttempts)
        h.now = 3300L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 3L, CELL, 2)), h.timer(3L))
        assertEquals(
            listOf(HandoverCommand.Schedule(SESSION, 4L, 7300L)),
            h.finished(3L, AttemptOutcome.FAILED),
        )
        assertEquals(3, h.failedAttempts)
        h.now = 7300L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 4L, CELL, 3)), h.timer(4L))
        assertEquals(
            listOf(HandoverCommand.FinalFailure(SESSION)),
            h.finished(4L, AttemptOutcome.FAILED),
        )
        assertEquals(4, h.failedAttempts)
        assertFalse(h.isRecoveryInProgress)
        assertEquals(emptyList<HandoverCommand>(), h.snap(cell()))
        assertEquals(emptyList<HandoverCommand>(), h.timer(4L))
        assertEquals(emptyList<HandoverCommand>(), h.finished(99L, AttemptOutcome.FAILED))
        h.begin(SESSION2, wifi())
        assertEquals(0, h.failedAttempts)
        assertEquals(WIFI, h.baselineToken)
    }

    @Test
    fun lossDuringBackoffKeepsBudgetAndRequiresNewDebounce() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.finished(1L, AttemptOutcome.FAILED)
        h.now = 400L
        assertEquals(listOf(HandoverCommand.CancelTimer(SESSION)), h.snap(null))
        assertEquals(1, h.failedAttempts)
        assertFalse(h.isRecoveryInProgress)
        h.now = 500L
        assertEquals(listOf(HandoverCommand.Schedule(SESSION, 3L, 800L)), h.snap(cell()))
        h.now = 799L
        assertEquals(emptyList<HandoverCommand>(), h.timer(3L))
        h.now = 800L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 2L, CELL, 1)), h.timer(3L))
    }

    @Test
    fun differentTargetDuringBackoffWinsAfterDebounceWithoutReset() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.finished(1L, AttemptOutcome.FAILED)
        h.now = 600L
        assertEquals(
            listOf(
                HandoverCommand.CancelTimer(SESSION),
                HandoverCommand.Schedule(SESSION, 3L, 900L),
            ),
            h.snap(eth()),
        )
        assertEquals(1, h.failedAttempts)
        h.now = 899L
        assertEquals(emptyList<HandoverCommand>(), h.timer(3L))
        h.now = 900L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 2L, ETH, 1)), h.timer(3L))
    }

    @Test
    fun successResetsBudgetAndAdoptsBaseline() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.SUCCEEDED))
        assertEquals(CELL, h.baselineToken)
        assertEquals(0, h.failedAttempts)
        assertFalse(h.isRecoveryInProgress)
        assertNull(h.targetToken)
        assertEquals(emptyList<HandoverCommand>(), h.snap(cell()))
        h.now = 1000L
        assertEquals(1, h.snap(wifi()).size)
    }

    @Test
    fun externalEstablishmentUpdatesBaselineWithoutTouchingBudget() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.finished(1L, AttemptOutcome.FAILED)
        h.now = 700L
        assertEquals(emptyList<HandoverCommand>(), h.external(eth()))
        assertEquals(ETH, h.baselineToken)
        assertEquals(1, h.failedAttempts)
        assertTrue(h.isRecoveryInProgress)
        h.now = 1300L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 2L, CELL, 1)), h.timer(2L))
    }

    @Test
    fun externalEstablishmentMatchingTargetCancelsDebounce() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        assertEquals(listOf(HandoverCommand.CancelTimer(SESSION)), h.external(cell()))
        assertEquals(CELL, h.baselineToken)
        assertEquals(0, h.failedAttempts)
        assertFalse(h.isRecoveryInProgress)
    }

    @Test
    fun recoveryInProgressTruthTable() {
        val h = Harness()
        h.begin(selected = wifi())
        assertFalse(h.isRecoveryInProgress)
        h.snap(cell())
        assertTrue(h.isRecoveryInProgress)
        h.now = 300L
        h.timer(1L)
        assertTrue(h.isRecoveryInProgress)
        h.finished(1L, AttemptOutcome.FAILED)
        assertTrue(h.isRecoveryInProgress)
        h.snap(null)
        assertFalse(h.isRecoveryInProgress)
        h.end()
        assertFalse(h.isRecoveryInProgress)
    }

    @Test
    fun exhaustedStateReportsNotInProgress() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.finished(1L, AttemptOutcome.FAILED)
        h.now = 1300L
        h.timer(2L)
        h.finished(2L, AttemptOutcome.FAILED)
        h.now = 3300L
        h.timer(3L)
        h.finished(3L, AttemptOutcome.FAILED)
        h.now = 7300L
        h.timer(4L)
        h.finished(4L, AttemptOutcome.FAILED)
        assertFalse(h.isRecoveryInProgress)
    }

    @Test
    fun cancelledOutcomeLeavesCounterUntouched() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.CANCELLED))
        assertEquals(0, h.failedAttempts)
        h.now = 400L
        assertEquals(1, h.snap(eth()).size)
        h.now = 700L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 2L, ETH, 0)), h.timer(2L))
    }

    @Test
    fun inFlightTargetLossCancelsAndLateSuccessCannotAdoptIt() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.now = 350L
        assertEquals(listOf(HandoverCommand.CancelActive(SESSION, 1L, "target-lost")), h.snap(null))
        assertFalse(h.isRecoveryInProgress)
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.SUCCEEDED))
        assertEquals(WIFI, h.baselineToken)
        assertEquals(0, h.failedAttempts)
    }

    @Test
    fun inFlightReplacementTargetDebouncesAndIgnoresLateOutcome() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        h.now = 350L
        assertEquals(listOf(HandoverCommand.CancelActive(SESSION, 1L, "target-changed"), HandoverCommand.Schedule(SESSION, 2L, 650L)), h.snap(eth()))
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.SUCCEEDED))
        assertEquals(0, h.failedAttempts)
        h.now = 650L
        assertEquals(listOf(HandoverCommand.StartAutomatic(SESSION, 2L, ETH, 0)), h.timer(2L))
        assertTrue(h.coordinator.isAttemptActive(SESSION, 2L))
        assertFalse(h.coordinator.isAttemptActive(SESSION, 1L))
    }

    @Test
    fun inFlightBaselineReturnCancelsStaleAttemptWithoutBudgetChange() {
        val h = Harness()
        h.begin(selected = wifi())
        h.snap(cell())
        h.now = 300L
        h.timer(1L)
        assertEquals(listOf(HandoverCommand.CancelActive(SESSION, 1L, "baseline-returned")), h.snap(wifi()))
        assertFalse(h.isRecoveryInProgress)
        assertEquals(emptyList<HandoverCommand>(), h.finished(1L, AttemptOutcome.FAILED))
        assertEquals(WIFI, h.baselineToken)
        assertEquals(0, h.failedAttempts)
    }
}
