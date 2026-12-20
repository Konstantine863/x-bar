package com.xrayclient.app.core

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FR-017: число потоков inference ограничено бюджетом CPU — не больше половины ядер,
 * не больше запрошенного, не ноль. Запас CPU остаётся VPN-туннелю (T028).
 */
class LlamaRunnerThreadsTest {

    @Test
    fun neverZeroNeverMoreThanRequested() {
        for (cores in listOf(1, 2, 4, 8)) {
            for (requested in listOf(1, 4, 8)) {
                val t = LlamaRunner.resolveInferenceThreads(cores, requested)
                assertTrue("threads must be >= 1 for cores=$cores requested=$requested", t >= 1)
                assertTrue("threads must be <= requested for cores=$cores requested=$requested", t <= requested)
            }
        }
    }

    @Test
    fun neverMoreThanHalfCores() {
        for (cores in listOf(1, 2, 4, 8)) {
            val t = LlamaRunner.resolveInferenceThreads(cores, 8)
            assertTrue(
                "threads must be <= max(1, cores/2) for cores=$cores, got $t",
                t <= maxOf(1, cores / 2)
            )
        }
    }

    @Test
    fun expectedValues() {
        // cores=1 -> max(1, 1/2)=1; cores=2 -> 1; cores=4 -> 2; cores=8 -> 4
        assertTrue(LlamaRunner.resolveInferenceThreads(1, 8) == 1)
        assertTrue(LlamaRunner.resolveInferenceThreads(2, 8) == 1)
        assertTrue(LlamaRunner.resolveInferenceThreads(4, 8) == 2)
        assertTrue(LlamaRunner.resolveInferenceThreads(8, 8) == 4)
        // requested ограничивает сверху
        assertTrue(LlamaRunner.resolveInferenceThreads(8, 3) == 3)
    }
}
