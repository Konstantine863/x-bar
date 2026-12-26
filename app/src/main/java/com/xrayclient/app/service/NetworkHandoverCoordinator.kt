package com.xrayclient.app.service

/**
 * Pure decision FSM for automatic Wi-Fi <-> SIM handover (specs/004-network-handover).
 * No Android imports; all time is supplied by the caller as monotonic milliseconds.
 * Contract: spec.md FR-001..FR-012, plan.md State Model, tasks.md T002/T005/T011/T016.
 */

enum class PhysicalTransport { WIFI, CELLULAR, ETHERNET, OTHER_PHYSICAL }

data class PhysicalNetwork(
    val token: Long,
    val transports: Set<PhysicalTransport>,
    val hasInternet: Boolean,
    val validated: Boolean,
) {
    val usable: Boolean get() = hasInternet && transports.isNotEmpty()
}

data class NetworkSnapshot(val selected: PhysicalNetwork?)

enum class AttemptOutcome { SUCCEEDED, FAILED, CANCELLED }

sealed interface HandoverCommand {
    data class StartAutomatic(
        val sessionId: Long,
        val requestId: Long,
        val targetToken: Long,
        val attempt: Int,
    ) : HandoverCommand

    data class CancelActive(
        val sessionId: Long,
        val requestId: Long,
        val reason: String,
    ) : HandoverCommand

    data class Schedule(val sessionId: Long, val timerId: Long, val dueAtMs: Long) : HandoverCommand

    data class CancelTimer(val sessionId: Long) : HandoverCommand

    data class FinalFailure(val sessionId: Long) : HandoverCommand
}

class NetworkHandoverCoordinator {

    private companion object {
        const val DEBOUNCE_MS = 300L
        const val BASE_BACKOFF_MS = 1000L
        const val MAX_FAILED_ATTEMPTS = 4
    }

    private sealed interface State {
        data class Idle(val baseline: PhysicalNetwork?) : State

        data class Debouncing(
            val target: PhysicalNetwork,
            val deadline: Long,
            val timerId: Long,
        ) : State

        data class InFlight(
            val target: PhysicalNetwork,
            val requestId: Long,
            val attempt: Int,
        ) : State

        data class Backoff(
            val target: PhysicalNetwork,
            val deadline: Long,
            val timerId: Long,
        ) : State

        object WaitingForReplacement : State

        object Exhausted : State
    }

    private var activeSessionId: Long? = null
    private var state: State = State.Idle(null)
    private var baseline: PhysicalNetwork? = null
    private var failCount = 0
    private var pendingRequestId: Long? = null
    private var timerSeq = 0L
    private var requestSeq = 0L

    val isRecoveryInProgress: Boolean
        @Synchronized get() =
            state is State.Debouncing || state is State.InFlight || state is State.Backoff

    val failedAttempts: Int
        @Synchronized get() = failCount

    val baselineToken: Long?
        @Synchronized get() = baseline?.token

    val targetToken: Long?
        @Synchronized get() = when (val s = state) {
            is State.Debouncing -> s.target.token
            is State.InFlight -> s.target.token
            is State.Backoff -> s.target.token
            else -> null
        }

    /**
     * Explicit user start (ACTION_START / ACTION_RECONNECT). Replaces the active session,
     * cancels whatever the previous session left pending and (by default) resets the budget.
     */
    @Synchronized
    fun beginUserSession(
        sessionId: Long,
        nowMs: Long,
        selected: PhysicalNetwork?,
        resetBudget: Boolean = true,
    ): List<HandoverCommand> {
        val old = activeSessionId
        val cleanup = if (old != null && old != sessionId) cleanupFor(old, "session-replaced") else emptyList()
        activeSessionId = sessionId
        if (resetBudget) failCount = 0
        pendingRequestId = null
        baseline = selected?.takeIf { it.usable }
        state = if (baseline != null) State.Idle(baseline) else State.WaitingForReplacement
        return cleanup
    }

    @Synchronized
    fun onSnapshot(
        sessionId: Long,
        nowMs: Long,
        snapshot: NetworkSnapshot,
    ): List<HandoverCommand> {
        if (sessionId != activeSessionId) return emptyList()
        val sel = snapshot.selected
        return when (val s = state) {
            is State.Exhausted -> emptyList()
            is State.Idle -> handleIdle(sessionId, sel, nowMs)
            is State.WaitingForReplacement -> handleWaiting(sessionId, sel, nowMs)
            is State.Debouncing -> handleWindow(sessionId, s.target, sel, nowMs)
            is State.Backoff -> handleWindow(sessionId, s.target, sel, nowMs)
            is State.InFlight -> handleInFlight(sessionId, s.target, s.requestId, sel, nowMs)
        }
    }

    @Synchronized
    fun onTimer(sessionId: Long, timerId: Long, nowMs: Long): List<HandoverCommand> {
        if (sessionId != activeSessionId) return emptyList()
        val (target, deadline, windowTimerId) = when (val s = state) {
            is State.Debouncing -> Triple(s.target, s.deadline, s.timerId)
            is State.Backoff -> Triple(s.target, s.deadline, s.timerId)
            else -> return emptyList()
        }
        if (windowTimerId != timerId) return emptyList()
        if (nowMs < deadline) return emptyList()
        if (!target.usable) {
            state = State.WaitingForReplacement
            return listOf(HandoverCommand.CancelTimer(sessionId))
        }
        val requestId = ++requestSeq
        pendingRequestId = requestId
        val attempt = failCount
        state = State.InFlight(target, requestId, attempt)
        return listOf(HandoverCommand.StartAutomatic(sessionId, requestId, target.token, attempt))
    }

    @Synchronized
    fun isAttemptActive(sessionId: Long, requestId: Long): Boolean {
        val s = state
        return sessionId == activeSessionId && s is State.InFlight &&
            s.requestId == requestId && pendingRequestId == requestId
    }

    @Synchronized
    fun onAttemptFinished(
        sessionId: Long,
        requestId: Long,
        outcome: AttemptOutcome,
        nowMs: Long,
    ): List<HandoverCommand> {
        if (sessionId != activeSessionId) return emptyList()
        val s = state
        if (s !is State.InFlight || s.requestId != requestId || pendingRequestId != requestId) {
            return emptyList()
        }
        pendingRequestId = null
        return when (outcome) {
            AttemptOutcome.SUCCEEDED -> {
                baseline = s.target
                failCount = 0
                state = State.Idle(baseline)
                emptyList()
            }
            AttemptOutcome.CANCELLED -> {
                state = if (baseline != null) State.Idle(baseline) else State.WaitingForReplacement
                emptyList()
            }
            AttemptOutcome.FAILED -> {
                failCount++
                when {
                    failCount >= MAX_FAILED_ATTEMPTS -> {
                        state = State.Exhausted
                        listOf(HandoverCommand.FinalFailure(sessionId))
                    }
                    s.target.usable -> {
                        val tId = ++timerSeq
                        val deadline = nowMs + (BASE_BACKOFF_MS shl (failCount - 1))
                        state = State.Backoff(s.target, deadline, tId)
                        listOf(HandoverCommand.Schedule(sessionId, tId, deadline))
                    }
                    else -> {
                        state = State.WaitingForReplacement
                        emptyList()
                    }
                }
            }
        }
    }

    @Synchronized
    fun onTunnelEstablishedExternally(
        sessionId: Long,
        nowMs: Long,
        selected: PhysicalNetwork?,
    ): List<HandoverCommand> {
        if (sessionId != activeSessionId) return emptyList()
        val usable = selected?.takeIf { it.usable }
        if (usable != null) {
            baseline = usable
            when (state) {
                // A real restart is still in progress: keep its retry budget and target.
                is State.Debouncing, is State.Backoff, is State.InFlight -> Unit
                // Idle, waiting or exhausted: an established external tunnel is the new baseline.
                else -> {
                    failCount = 0
                    state = State.Idle(usable)
                    return emptyList()
                }
            }
        }
        val target = when (val s = state) {
            is State.Debouncing -> s.target
            is State.Backoff -> s.target
            else -> null
        }
        if (target == null) return emptyList()
        val base = baseline
        if (base != null && target.token == base.token) {
            failCount = 0
            state = State.Idle(base)
            return listOf(HandoverCommand.CancelTimer(sessionId))
        }
        return emptyList()
    }

    @Synchronized
    fun endSession(sessionId: Long): List<HandoverCommand> {
        if (sessionId != activeSessionId) return emptyList()
        val cleanup = cleanupFor(sessionId, "session-end")
        activeSessionId = null
        state = State.Idle(null)
        baseline = null
        failCount = 0
        pendingRequestId = null
        return cleanup
    }

    private fun cleanupFor(sid: Long, reason: String): List<HandoverCommand> =
        when (val s = state) {
            is State.Debouncing, is State.Backoff -> listOf(HandoverCommand.CancelTimer(sid))
            is State.InFlight -> listOf(HandoverCommand.CancelActive(sid, s.requestId, reason))
            else -> emptyList()
        }

    private fun handleIdle(sid: Long, sel: PhysicalNetwork?, nowMs: Long): List<HandoverCommand> {
        if (sel == null) return emptyList()
        val base = baseline
        if (base == null) {
            if (sel.usable) {
                baseline = sel
                state = State.Idle(sel)
            }
            return emptyList()
        }
        if (!sel.usable || sel.token == base.token) return emptyList()
        return scheduleDebounce(sid, sel, nowMs, emptyList())
    }

    private fun handleWaiting(sid: Long, sel: PhysicalNetwork?, nowMs: Long): List<HandoverCommand> {
        if (sel == null || !sel.usable) return emptyList()
        val base = baseline
        if (base == null) {
            baseline = sel
            state = State.Idle(sel)
            return emptyList()
        }
        if (sel.token == base.token) {
            state = State.Idle(base)
            return emptyList()
        }
        return scheduleDebounce(sid, sel, nowMs, emptyList())
    }

    private fun handleWindow(
        sid: Long,
        target: PhysicalNetwork,
        sel: PhysicalNetwork?,
        nowMs: Long,
    ): List<HandoverCommand> {
        if (sel == null) return loseTarget(sid)
        if (sel.token == target.token) {
            return if (sel.usable) emptyList() else loseTarget(sid)
        }
        if (!sel.usable) return loseTarget(sid)
        val base = baseline
        if (base != null && sel.token == base.token) {
            state = State.Idle(base)
            return listOf(HandoverCommand.CancelTimer(sid))
        }
        return scheduleDebounce(sid, sel, nowMs, listOf(HandoverCommand.CancelTimer(sid)))
    }

    private fun handleInFlight(
        sid: Long,
        target: PhysicalNetwork,
        requestId: Long,
        sel: PhysicalNetwork?,
        nowMs: Long,
    ): List<HandoverCommand> {
        val base = baseline
        // The attempt was for a network that is gone: cancel it and wait for a usable replacement.
        if (sel == null || !sel.usable) {
            pendingRequestId = null
            state = if (base != null) State.Idle(base) else State.WaitingForReplacement
            return listOf(HandoverCommand.CancelActive(sid, requestId, "target-lost"))
        }
        if (sel.token == target.token) return emptyList()
        // Physical network bounced back to the baseline: keep the existing tunnel.
        if (base != null && sel.token == base.token) {
            pendingRequestId = null
            state = State.Idle(base)
            return listOf(HandoverCommand.CancelActive(sid, requestId, "baseline-returned"))
        }
        pendingRequestId = null
        val timerId = ++timerSeq
        val deadline = nowMs + DEBOUNCE_MS
        state = State.Debouncing(sel, deadline, timerId)
        return listOf(
            HandoverCommand.CancelActive(sid, requestId, "target-changed"),
            HandoverCommand.Schedule(sid, timerId, deadline),
        )
    }

    private fun loseTarget(sid: Long): List<HandoverCommand> {
        state = State.WaitingForReplacement
        return listOf(HandoverCommand.CancelTimer(sid))
    }

    private fun scheduleDebounce(
        sid: Long,
        target: PhysicalNetwork,
        nowMs: Long,
        pre: List<HandoverCommand>,
    ): List<HandoverCommand> {
        val timerId = ++timerSeq
        val deadline = nowMs + DEBOUNCE_MS
        state = State.Debouncing(target, deadline, timerId)
        return pre + HandoverCommand.Schedule(sid, timerId, deadline)
    }
}
