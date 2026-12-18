package com.myhealthappcar.data.bluetooth

import com.myhealthappcar.obd.ObdTimeoutException
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ResponseInboxTest {

    private fun ResponseInbox.feed(text: String) = feed(text.toByteArray(Charsets.ISO_8859_1))

    private suspend inline fun <reified T : Throwable> assertFailsWith(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw e
        }
        fail("Se esperaba ${T::class.java.simpleName}")
        throw AssertionError()
    }

    @Test
    fun returnsAResponseAlreadyReceived() = runTest {
        val inbox = ResponseInbox()
        inbox.feed("41 00\r>")
        assertEquals("41 00\r", inbox.await(1_000))
    }

    @Test
    fun waitsUntilThePromptArrives() = runTest {
        val inbox = ResponseInbox()
        val pending = async { inbox.await(10_000) }
        yield()
        inbox.feed("41 0C")
        yield()
        assertTrue(pending.isActive)
        inbox.feed(" 1A F8\r>")
        assertEquals("41 0C 1A F8\r", pending.await())
    }

    @Test
    fun deliversSeveralResponsesInOrder() = runTest {
        val inbox = ResponseInbox()
        inbox.feed("A\r>B\r>")
        assertEquals("A\r", inbox.await(1_000))
        assertEquals("B\r", inbox.await(1_000))
    }

    @Test
    fun timesOutWithObdTimeoutExceptionWhenNoPromptArrives() = runTest {
        val inbox = ResponseInbox()
        inbox.feed("SEARCHING...")
        assertFailsWith<ObdTimeoutException> { inbox.await(5_000) }
    }

    @Test
    fun failWakesAPendingReadWithTheCause() = runTest {
        val inbox = ResponseInbox()
        val pending = async { runCatching { inbox.await(60_000) } }
        yield()
        inbox.fail(IOException("enlace perdido"))
        val error = pending.await().exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals("enlace perdido", error?.message)
    }

    @Test
    fun failAffectsFutureReadsToo() = runTest {
        val inbox = ResponseInbox()
        inbox.fail(IOException("cerrado"))
        assertFailsWith<IOException> { inbox.await(1_000) }
    }

    @Test
    fun responsesAlreadyQueuedAreDeliveredBeforeTheFailure() = runTest {
        val inbox = ResponseInbox()
        inbox.feed("OK\r>")
        inbox.fail(IOException("cerrado"))
        assertEquals("OK\r", inbox.await(1_000))
        assertFailsWith<IOException> { inbox.await(1_000) }
    }

    @Test
    fun theFirstFailureCauseWins() = runTest {
        val inbox = ResponseInbox()
        inbox.fail(IOException("primera"))
        inbox.fail(IOException("segunda"))
        assertEquals("primera", assertFailsWith<IOException> { inbox.await(1_000) }.message)
    }

    @Test
    fun isFailedReflectsWhetherFailWasCalled() = runTest {
        val inbox = ResponseInbox()
        assertFalse(inbox.isFailed)
        inbox.fail(IOException("cerrado"))
        assertTrue(inbox.isFailed)
    }

    @Test
    fun feedAfterFailureDoesNotThrow() = runTest {
        val inbox = ResponseInbox()
        inbox.fail(IOException("cerrado"))
        inbox.feed("LATE\r>")
    }

    @Test
    fun discardStaleDropsPartialTextAndQueuedResponses() = runTest {
        val inbox = ResponseInbox()
        inbox.feed("OLD\r>PART")
        inbox.discardStale()
        inbox.feed("IAL\r>")
        // Lo parcial anterior se descarto: solo queda lo recibido tras discardStale.
        assertEquals("IAL\r", inbox.await(1_000))
        assertFailsWith<ObdTimeoutException> { inbox.await(100) }
    }
}
