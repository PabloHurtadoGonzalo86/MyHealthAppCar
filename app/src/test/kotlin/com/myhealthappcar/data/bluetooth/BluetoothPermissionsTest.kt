package com.myhealthappcar.data.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothPermissionsTest {

    private val scanAndConnect = listOf(
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_CONNECT",
    )
    private val fineLocation = listOf("android.permission.ACCESS_FINE_LOCATION")

    @Test
    fun api31AndAboveNeedScanAndConnect() {
        assertEquals(scanAndConnect, requiredBluetoothPermissions(31))
        assertEquals(scanAndConnect, requiredBluetoothPermissions(34))
        assertEquals(scanAndConnect, requiredBluetoothPermissions(36))
    }

    @Test
    fun api26To30NeedOnlyFineLocation() {
        assertEquals(fineLocation, requiredBluetoothPermissions(26))
        assertEquals(fineLocation, requiredBluetoothPermissions(30))
    }
}
