package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class RetiringWorkersTest {
    @Test
    fun keepsSlowWorkerAndRetriesStopUntilThreadExits() {
        val release = CountDownLatch(1)
        val worker = Any()
        val thread = Thread({ release.await() }, "retired-test")
        thread.start()
        val retiring = RetiringWorkers<Any>(joinTimeoutMs = 50)
        retiring.add(worker, thread)
        val stops = AtomicInteger()

        val alive = retiring.stopAndJoin { stops.incrementAndGet() }

        assertEquals(listOf(worker), alive)
        assertTrue(retiring.hasAlive())
        assertEquals(1, stops.get())

        val aliveAgain = retiring.stopAndJoin {
            stops.incrementAndGet()
            release.countDown()
        }

        assertTrue(aliveAgain.isEmpty())
        assertEquals(2, stops.get())
        assertFalse(retiring.hasAlive())
        thread.join(1000)
        assertFalse(thread.isAlive)
    }

    @Test
    fun prunesFinishedWorkersWithoutStoppingAgain() {
        val worker = Any()
        val thread = Thread({}, "done-test")
        thread.start()
        thread.join(1000)
        val retiring = RetiringWorkers<Any>(joinTimeoutMs = 50)
        retiring.add(worker, thread)

        assertFalse(retiring.hasAlive())
        assertTrue(retiring.stopAndJoin { error("завершённый поток не должен останавливаться повторно") }.isEmpty())
    }
}
