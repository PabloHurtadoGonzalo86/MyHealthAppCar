package com.myhealthappcar.data.bluetooth

import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_INDICATE
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_NOTIFY
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_READ
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_WRITE
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GattLayoutSelectorTest {

    private fun service(uuid: UUID, vararg characteristics: GattCharacteristicInfo) =
        GattServiceInfo(uuid, characteristics.toList())

    private fun characteristic(uuid: UUID, properties: Int) = GattCharacteristicInfo(uuid, properties)

    private val genericAccess = service(bluetoothUuid(0x1800), characteristic(bluetoothUuid(0x2A00), PROPERTY_READ))

    private val obdLink = service(
        OBDLINK_SERVICE_UUID,
        characteristic(OBDLINK_NOTIFY_UUID, PROPERTY_READ or PROPERTY_NOTIFY),
        characteristic(OBDLINK_WRITE_UUID, PROPERTY_WRITE or PROPERTY_WRITE_NO_RESPONSE),
    )

    private val ffe0 = service(
        FFE0_SERVICE_UUID,
        characteristic(FFE1_CHARACTERISTIC_UUID, PROPERTY_READ or PROPERTY_NOTIFY or PROPERTY_WRITE_NO_RESPONSE),
    )

    private val nordicUart = service(
        UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E"),
        characteristic(UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E"), PROPERTY_WRITE or PROPERTY_WRITE_NO_RESPONSE),
        characteristic(UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E"), PROPERTY_NOTIFY),
    )

    @Test
    fun shortUuidIsExpandedToTheBluetoothBase() {
        assertEquals(UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"), bluetoothUuid(0xFFF0))
        assertEquals(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"), bluetoothUuid(0x2902))
        assertEquals(UUID.fromString("00000001-0000-1000-8000-00805f9b34fb"), bluetoothUuid(0x1))
    }

    @Test
    fun obdLinkCxDocumentedLayoutIsPickedFirst() {
        val layout = selectGattLayout(listOf(genericAccess, obdLink))
        assertNotNull(layout)
        assertEquals(GattLayoutKind.OBDLINK_CX_DOCUMENTED, layout?.kind)
        assertEquals(1, layout?.serviceIndex)
        assertEquals(bluetoothUuid(0xFFF1), layout?.notifyUuid)
        assertEquals(bluetoothUuid(0xFFF2), layout?.writeUuid)
        assertEquals(true, layout?.writeWithResponse)
    }

    @Test
    fun obdLinkBeatsFfe0AndGenericWhenAllArePresent() {
        val layout = selectGattLayout(listOf(nordicUart, ffe0, obdLink))
        assertEquals(GattLayoutKind.OBDLINK_CX_DOCUMENTED, layout?.kind)
        assertEquals(2, layout?.serviceIndex)
    }

    @Test
    fun writeWithoutResponseIsUsedOnlyWhenWriteIsMissing() {
        val noResponseOnly = service(
            OBDLINK_SERVICE_UUID,
            characteristic(OBDLINK_NOTIFY_UUID, PROPERTY_NOTIFY),
            characteristic(OBDLINK_WRITE_UUID, PROPERTY_WRITE_NO_RESPONSE),
        )
        assertEquals(false, selectGattLayout(listOf(noResponseOnly))?.writeWithResponse)
        assertEquals(true, selectGattLayout(listOf(obdLink))?.writeWithResponse)
    }

    @Test
    fun incompleteObdLinkServiceFallsThroughToTheNextLayout() {
        val onlyNotify = service(OBDLINK_SERVICE_UUID, characteristic(OBDLINK_NOTIFY_UUID, PROPERTY_NOTIFY))
        val layout = selectGattLayout(listOf(onlyNotify, ffe0))
        assertEquals(GattLayoutKind.FFE0_UNVERIFIED, layout?.kind)
    }

    @Test
    fun ffe0UsesTheSameCharacteristicForNotifyAndWrite() {
        val layout = selectGattLayout(listOf(genericAccess, ffe0))
        assertEquals(GattLayoutKind.FFE0_UNVERIFIED, layout?.kind)
        assertEquals(1, layout?.serviceIndex)
        assertEquals(bluetoothUuid(0xFFE1), layout?.notifyUuid)
        assertEquals(bluetoothUuid(0xFFE1), layout?.writeUuid)
        assertEquals(false, layout?.writeWithResponse)
    }

    @Test
    fun ffe0WithoutWriteIsNotAccepted() {
        val notifyOnly = service(FFE0_SERVICE_UUID, characteristic(FFE1_CHARACTERISTIC_UUID, PROPERTY_NOTIFY))
        assertNull(selectGattLayout(listOf(notifyOnly)))
    }

    @Test
    fun genericFallbackPairsNotifyWithAnotherWriteCharacteristic() {
        val layout = selectGattLayout(listOf(genericAccess, nordicUart))
        assertEquals(GattLayoutKind.GENERIC_FALLBACK, layout?.kind)
        assertEquals(1, layout?.serviceIndex)
        assertEquals(UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E"), layout?.notifyUuid)
        assertEquals(UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E"), layout?.writeUuid)
        assertEquals(true, layout?.writeWithResponse)
    }

    @Test
    fun genericFallbackAcceptsASingleCharacteristicThatDoesBoth() {
        val custom = UUID.fromString("0000ABF0-0000-1000-8000-00805F9B34FB")
        val chr = UUID.fromString("0000ABF1-0000-1000-8000-00805F9B34FB")
        val layout = selectGattLayout(listOf(service(custom, characteristic(chr, PROPERTY_NOTIFY or PROPERTY_WRITE))))
        assertEquals(GattLayoutKind.GENERIC_FALLBACK, layout?.kind)
        assertEquals(chr, layout?.notifyUuid)
        assertEquals(chr, layout?.writeUuid)
    }

    @Test
    fun genericFallbackAcceptsIndicateAsNotification() {
        val svc = UUID.fromString("0000ABF0-0000-1000-8000-00805F9B34FB")
        val ind = UUID.fromString("0000ABF1-0000-1000-8000-00805F9B34FB")
        val wr = UUID.fromString("0000ABF2-0000-1000-8000-00805F9B34FB")
        val layout = selectGattLayout(
            listOf(service(svc, characteristic(ind, PROPERTY_INDICATE), characteristic(wr, PROPERTY_WRITE_NO_RESPONSE))),
        )
        assertEquals(ind, layout?.notifyUuid)
        assertEquals(wr, layout?.writeUuid)
        assertEquals(false, layout?.writeWithResponse)
    }

    @Test
    fun genericFallbackTakesTheFirstMatchingService() {
        val layout = selectGattLayout(listOf(genericAccess, nordicUart, nordicUart.copy(uuid = bluetoothUuid(0xABCD))))
        assertEquals(1, layout?.serviceIndex)
    }

    @Test
    fun genericFallbackSkipsFirmwareUpdateServices() {
        val dfu = service(
            bluetoothUuid(0xFE59),
            characteristic(UUID.fromString("8EC90001-F315-4F60-9FB8-838830DAEA50"), PROPERTY_NOTIFY or PROPERTY_WRITE),
        )
        val layout = selectGattLayout(listOf(dfu, nordicUart))
        assertEquals(GattLayoutKind.GENERIC_FALLBACK, layout?.kind)
        assertEquals(1, layout?.serviceIndex)
        assertNull(selectGattLayout(listOf(dfu)))
    }

    @Test
    fun returnsNullWhenNoServiceHasAUsablePair() {
        val readOnly = service(UUID.randomUUID(), characteristic(UUID.randomUUID(), PROPERTY_READ))
        val writeOnly = service(UUID.randomUUID(), characteristic(UUID.randomUUID(), PROPERTY_WRITE))
        val notifyOnly = service(UUID.randomUUID(), characteristic(UUID.randomUUID(), PROPERTY_NOTIFY))
        assertNull(selectGattLayout(emptyList()))
        assertNull(selectGattLayout(listOf(genericAccess, readOnly, writeOnly, notifyOnly)))
    }

    @Test
    fun characteristicPropertyHelpersFollowTheBitMask() {
        assertTrue(GattCharacteristicInfo(UUID.randomUUID(), PROPERTY_INDICATE).canNotify)
        assertFalse(GattCharacteristicInfo(UUID.randomUUID(), PROPERTY_READ).canNotify)
        assertTrue(GattCharacteristicInfo(UUID.randomUUID(), PROPERTY_WRITE_NO_RESPONSE).canWrite)
        assertFalse(GattCharacteristicInfo(UUID.randomUUID(), PROPERTY_WRITE_NO_RESPONSE).canWriteWithResponse)
    }
}
