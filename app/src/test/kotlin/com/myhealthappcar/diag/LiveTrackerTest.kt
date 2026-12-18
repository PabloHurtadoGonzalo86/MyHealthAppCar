package com.myhealthappcar.diag

import com.myhealthappcar.obd.PidReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTrackerTest {
    private var now = 1_000_000L
    private val tracker = LiveTracker(maxAgeMillis = 10_000L, clock = { now })

    private fun reading(pid: Int, value: Double, unit: String = "u") = PidReading(pid, "x", value, unit)

    @Test
    fun freshReadingsAreShown() {
        tracker.update(mapOf(LiveSpecs.PID_RPM to reading(LiveSpecs.PID_RPM, 1420.0), 0x05 to reading(0x05, 88.0, "°C")))
        val state = tracker.toUiState()
        assertEquals(1420, state.rpm)
        assertEquals(listOf("Refrigerante"), state.readings.map { it.label })
        assertEquals("88", state.readings.single().value)
    }

    @Test
    fun aReadingThatStopsBeingRenewedExpires() {
        tracker.update(mapOf(LiveSpecs.PID_RPM to reading(LiveSpecs.PID_RPM, 1420.0), 0x05 to reading(0x05, 88.0)))
        now += 10_000L // justo en el limite: aun vale
        assertEquals(1420, tracker.toUiState().rpm)
        now += 1L
        val state = tracker.toUiState()
        assertNull(state.rpm)
        assertTrue(state.readings.isEmpty())
    }

    @Test
    fun onlyTheStalePidDisappearsWhileOthersKeepUpdating() {
        tracker.update(mapOf(0x05 to reading(0x05, 88.0), 0x5C to reading(0x5C, 90.0)))
        now += 8_000L
        tracker.update(mapOf(0x5C to reading(0x5C, 91.0))) // el 0x05 deja de contestar
        now += 3_000L
        val state = tracker.toUiState()
        assertEquals(listOf("Aceite motor"), state.readings.map { it.label })
        assertEquals("91", state.readings.single().value)
    }

    @Test
    fun anExpiredPidComesBackWhenItAnswersAgain() {
        tracker.update(mapOf(0x05 to reading(0x05, 88.0)))
        now += 20_000L
        assertTrue(tracker.toUiState().readings.isEmpty())
        tracker.update(mapOf(0x05 to reading(0x05, 90.0)))
        assertEquals("90", tracker.toUiState().readings.single().value)
    }

    @Test
    fun resetClearsEverything() {
        tracker.update(mapOf(LiveSpecs.PID_SPEED to reading(LiveSpecs.PID_SPEED, 54.0), 0x05 to reading(0x05, 88.0)))
        tracker.reset()
        val state = tracker.toUiState()
        assertNull(state.speedKmh)
        assertTrue(state.readings.isEmpty())
    }

    @Test
    fun formatsNumbersWithSpanishConventions() {
        assertEquals("14,1", LiveTracker.format(14.1, 1))
        assertEquals("1.420", LiveTracker.format(1420.0, 0))
    }
}
