package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficDeltaCounterTest {
    @Test
    fun returnsOnlyIncreaseBetweenSnapshots() {
        val counter = TrafficDeltaCounter()

        assertEquals(25083L to 34001L, counter.consume(up = 25083L, down = 34001L))
        assertEquals(0L to 0L, counter.consume(up = 25083L, down = 34001L))
        assertEquals(100L to 200L, counter.consume(up = 25183L, down = 34201L))
    }

    @Test
    fun resetStartsNewSessionFromZero() {
        val counter = TrafficDeltaCounter()
        counter.consume(up = 25083L, down = 34001L)

        counter.reset()

        assertEquals(500L to 700L, counter.consume(up = 500L, down = 700L))
    }

    @Test
    fun counterRollbackDoesNotReturnNegativeTraffic() {
        val counter = TrafficDeltaCounter()
        counter.consume(up = 1000L, down = 2000L)

        assertEquals(0L to 0L, counter.consume(up = 400L, down = 300L))
        assertEquals(100L to 50L, counter.consume(up = 500L, down = 350L))
    }
}
