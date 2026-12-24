package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LlamaRunnerProcessTest {
    private class FakeProcess(
        private val ignoreDestroy: Boolean = false,
        private val ignoreForcible: Boolean = false,
    ) : Process() {
        private val exited = CountDownLatch(1)
        @Volatile private var alive = true
        val destroyCalls = AtomicInteger()
        val forcibleCalls = AtomicInteger()

        fun finish() {
            alive = false
            exited.countDown()
        }

        override fun destroy() {
            destroyCalls.incrementAndGet()
            if (!ignoreDestroy) finish()
        }

        override fun destroyForcibly(): Process {
            forcibleCalls.incrementAndGet()
            if (!ignoreForcible) finish()
            return this
        }

        override fun isAlive(): Boolean = alive
        override fun waitFor(): Int { exited.await(); return 0 }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = exited.await(timeout, unit)
        override fun exitValue(): Int = if (alive) throw IllegalThreadStateException() else 0
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
    }

    @Test
    fun allowsOnlyOneProcessAndOldCompletionDoesNotReleaseSuccessor() {
        val owner = SingleProcessOwner(terminateTimeoutMs = 50)
        val first = FakeProcess()
        val launches = AtomicInteger()

        assertSame(first, owner.launch { launches.incrementAndGet(); first })
        assertNull(owner.launch { launches.incrementAndGet(); FakeProcess() })
        assertEquals(1, launches.get())

        owner.terminateRunning()
        assertEquals(1, first.destroyCalls.get())
        assertEquals(0, first.forcibleCalls.get())
        assertFalse(first.isAlive)

        val second = FakeProcess()
        assertSame(second, owner.launch { second })
        owner.release(first)
        assertNull(owner.launch { FakeProcess() })

        owner.terminateRunning()
        assertFalse(second.isAlive)
        val third = FakeProcess()
        assertSame(third, owner.launch { third })
    }

    @Test
    fun escalatesToForcedTerminationAfterGracePeriod() {
        val owner = SingleProcessOwner(terminateTimeoutMs = 20) { it.destroyForcibly() }
        val stubborn = FakeProcess(ignoreDestroy = true)
        assertSame(stubborn, owner.launch { stubborn })

        owner.terminateRunning()

        assertEquals(1, stubborn.destroyCalls.get())
        assertEquals(1, stubborn.forcibleCalls.get())
        assertFalse(stubborn.isAlive)
        val next = FakeProcess()
        assertSame(next, owner.launch { next })
    }

    @Test
    fun keepsOwnershipWhileProcessIsStillAlive() {
        val owner = SingleProcessOwner(terminateTimeoutMs = 20) { it.destroyForcibly() }
        val immortal = FakeProcess(ignoreDestroy = true, ignoreForcible = true)
        assertSame(immortal, owner.launch { immortal })

        owner.terminateRunning()

        assertEquals(1, immortal.destroyCalls.get())
        assertEquals(1, immortal.forcibleCalls.get())
        assertNull(owner.launch { FakeProcess() })
        assertTrue(immortal.isAlive)

        immortal.finish()
        owner.release(immortal)
        assertNotNull(owner.launch { FakeProcess() })
    }
}
