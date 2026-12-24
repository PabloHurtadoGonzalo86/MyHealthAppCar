package com.myhealthappcar.diag

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Último escaneo» solo si hubo un auto-escaneo terminado; una simple lectura se llama «Última lectura». */
class UiMapperTimeTest {
    private val zone = ZoneId.of("Europe/Madrid")

    private fun at(day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val now = at(24, 15, 0)

    private fun text(scan: Long?, read: Long?) = UiMapper.lastScanText(scan, read, now, zone)

    @Test
    fun nothingReadYet() {
        assertEquals("Sin escanear todavía", text(null, null))
    }

    @Test
    fun aReadingWithoutAScanIsNotAScan() {
        assertEquals("Última lectura · hoy 14:26", text(null, at(24, 14, 26)))
    }

    @Test
    fun aScanThatCouldNotRereadTheCarDoesNotDateOlderData() {
        assertEquals("Última lectura · hoy 14:26 · escaneo hoy 09:05", text(at(24, 9, 5), at(24, 14, 26)))
        assertEquals("Última lectura · hoy 09:05 · escaneo hoy 14:26", text(at(24, 14, 26), at(24, 9, 5)))
        assertEquals("Último escaneo · hoy 14:26", text(at(24, 14, 26), at(24, 14, 26)))
        assertEquals("Último escaneo · hoy 09:05", text(at(24, 9, 5), null))
    }

    @Test
    fun yesterdayAndEarlierDaysAreNotToday() {
        assertEquals("Última lectura · ayer 23:50", text(null, at(23, 23, 50)))
        val older = text(at(20, 9, 5), null)
        assertTrue(older, older.startsWith("Último escaneo · 20 ") && older.endsWith(" 09:05"))
    }
}
