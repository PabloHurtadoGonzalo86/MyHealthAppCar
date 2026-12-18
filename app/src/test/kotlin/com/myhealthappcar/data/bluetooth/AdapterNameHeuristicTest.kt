package com.myhealthappcar.data.bluetooth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdapterNameHeuristicTest {

    @Test
    fun knownObdBrandsAreRecognisedIgnoringCase() {
        listOf("OBDII", "obdlink cx", "ELM327 v2.1", "Vgate iCar Pro", "vLinker MC+", "Veepeak OBDCheck BLE", "iCar2")
            .forEach { name -> assertTrue(name, isLikelyObdName(name)) }
    }

    @Test
    fun unrelatedNamesAreNotFlagged() {
        listOf("JBL Flip 5", "Galaxy Buds2", "", "   ")
            .forEach { name -> assertFalse(name, isLikelyObdName(name)) }
        assertFalse(isLikelyObdName(null))
    }

    @Test
    fun theHeuristicIsOnlyAHintAndCanMisfire() {
        // "Helmet" contiene "ELM": por eso likelyObd nunca debe tratarse como una verificacion.
        assertTrue(isLikelyObdName("Helmet speaker"))
    }
}
