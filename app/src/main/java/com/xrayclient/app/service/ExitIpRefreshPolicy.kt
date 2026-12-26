package com.xrayclient.app.service

/** Расписание опроса внешнего IP: быстрые повторы после сбоя и периодическое обновление после успеха. */
internal class ExitIpRefreshPolicy(
    private val refreshIntervalMs: Long,
    private val retryDelayMs: Long,
    private val maxImmediateAttempts: Int
) {
    private var consecutiveFailures = 0

    fun nextDelayMs(success: Boolean): Long {
        if (success) {
            consecutiveFailures = 0
            return refreshIntervalMs
        }
        consecutiveFailures++
        if (consecutiveFailures >= maxImmediateAttempts) {
            consecutiveFailures = 0
            return refreshIntervalMs
        }
        return retryDelayMs
    }
}
