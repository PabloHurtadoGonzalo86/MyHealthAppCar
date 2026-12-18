package com.myhealthappcar.data.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptAccumulatorTest {

    private val accumulator = PromptAccumulator()

    private fun PromptAccumulator.feed(text: String): List<String> =
        append(text.toByteArray(Charsets.ISO_8859_1))

    @Test
    fun completeResponseIsReturnedWithoutPrompt() {
        assertEquals(listOf("41 0C 1A F8\r\r"), accumulator.feed("41 0C 1A F8\r\r>"))
        assertEquals("", accumulator.pending)
    }

    @Test
    fun noPromptYetReturnsNothingAndKeepsPartialText() {
        assertTrue(accumulator.feed("41 0C").isEmpty())
        assertEquals("41 0C", accumulator.pending)
    }

    @Test
    fun responseSplitInSeveralChunksIsReassembled() {
        assertTrue(accumulator.feed("41 0C").isEmpty())
        assertTrue(accumulator.feed(" 1A F8\r").isEmpty())
        assertEquals(listOf("41 0C 1A F8\r\r"), accumulator.feed("\r>"))
    }

    @Test
    fun promptAloneInItsOwnChunkClosesTheResponse() {
        assertTrue(accumulator.feed("OK\r").isEmpty())
        assertEquals(listOf("OK\r"), accumulator.feed(">"))
    }

    @Test
    fun byteByByteDeliveryGivesTheSameResult() {
        val all = mutableListOf<String>()
        for (byte in "SEARCHING...\r41 00 BE 3E A8 11\r\r>".toByteArray(Charsets.ISO_8859_1)) {
            all += accumulator.append(byteArrayOf(byte))
        }
        assertEquals(listOf("SEARCHING...\r41 00 BE 3E A8 11\r\r"), all)
    }

    @Test
    fun nulBytesAreStripped() {
        val bytes = byteArrayOf(0x00, '4'.code.toByte(), '1'.code.toByte(), 0x00, 0x00, '\r'.code.toByte(), '>'.code.toByte(), 0x00)
        assertEquals(listOf("41\r"), accumulator.append(bytes))
        assertEquals("", accumulator.pending)
    }

    @Test
    fun nulOnlyChunkChangesNothing() {
        assertTrue(accumulator.feed("AB").isEmpty())
        assertTrue(accumulator.append(byteArrayOf(0x00, 0x00)).isEmpty())
        assertEquals("AB", accumulator.pending)
    }

    @Test
    fun promptAtTheVeryStartYieldsAnEmptyResponse() {
        assertEquals(listOf(""), accumulator.feed(">"))
        assertEquals(listOf("", "OK\r"), accumulator.feed(">OK\r>"))
    }

    @Test
    fun severalPromptsInOneChunkYieldSeveralResponsesInOrder() {
        assertEquals(listOf("A\r", "B\r", "C\r"), accumulator.feed("A\r>B\r>C\r>"))
    }

    @Test
    fun consecutivePromptsYieldEmptyResponses() {
        assertEquals(listOf("", ""), accumulator.feed(">>"))
    }

    @Test
    fun textAfterThePromptStaysPendingForTheNextResponse() {
        assertEquals(listOf("A\r"), accumulator.feed("A\r>B"))
        assertEquals("B", accumulator.pending)
        assertEquals(listOf("BC\r"), accumulator.feed("C\r>"))
    }

    @Test
    fun carriageReturnsAndLineFeedsAreKeptAndDoNotCloseTheResponse() {
        assertEquals(listOf("A\r\nB\n\r"), accumulator.feed("A\r\nB\n\r>"))
    }

    @Test
    fun highBytesAreDecodedAsLatin1WithoutNegativeValues() {
        val result = accumulator.append(byteArrayOf(0x80.toByte(), 0xFF.toByte(), '>'.code.toByte()))
        assertEquals(listOf("\u0080ÿ"), result)
    }

    @Test
    fun onlyTheFirstLengthBytesAreProcessed() {
        val chunk = "AB>CD>".toByteArray(Charsets.ISO_8859_1)
        assertEquals(listOf("AB"), accumulator.append(chunk, 3))
        assertEquals("", accumulator.pending)
    }

    @Test
    fun invalidLengthIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { accumulator.append(ByteArray(2), 3) }
        assertThrows(IllegalArgumentException::class.java) { accumulator.append(ByteArray(2), -1) }
    }

    @Test
    fun clearDiscardsPartialText() {
        accumulator.feed("PARTIAL")
        accumulator.clear()
        assertEquals("", accumulator.pending)
        assertEquals(listOf("X"), accumulator.feed("X>"))
    }

    @Test
    fun oldestTextIsDroppedWhenTheLimitIsExceededWithoutPrompt() {
        val small = PromptAccumulator(maxPendingChars = 4)
        assertTrue(small.feed("abcdefgh").isEmpty())
        assertEquals("efgh", small.pending)
        // El recorte se aplica al final de cada append: dentro de un mismo trozo puede superarse.
        assertEquals(listOf("efghi"), small.feed("i>"))
    }

    @Test
    fun limitMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { PromptAccumulator(maxPendingChars = 0) }
    }
}
