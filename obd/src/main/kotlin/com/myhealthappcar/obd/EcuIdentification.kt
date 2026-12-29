package com.myhealthappcar.obd

/**
 * The two UDS ReadDataByIdentifier (service 0x22, read-only) identifiers with which the library asks an ECU which part it is.
 *
 * Source: opendbc (https://github.com/commaai/opendbc, MIT licence, commit
 * d457730c4e736655cff68a78b36d0a033d8d7725), which reads them from many Honda
 * models to recognise their ECUs: `F181` is APPLICATION_SOFTWARE_IDENTIFICATION in `opendbc/car/uds.py` and `F112` is
 * HONDA_ALT_VERSION_REQUEST in `opendbc/car/honda/values.py`. There the answer is a Honda part number in ASCII padded with 00
 * (`57114-T5R-L020`). Neither is verified on a 2026 Jazz. The identifiers of the VIN (`F190`) and of the serial number of the
 * ECU (`F18C`) are left out on purpose: they identify this car, not the kind of ECU.
 */
public object EcuIdentification {
    /** In the order in which they are asked; the second one only when the first gives no answer. */
    public val DIDS: List<Int> = listOf(0xF181, 0xF112)

    /** The text of an answer without its 00 padding; null when it is not plain printable ASCII, which is not guessed at. */
    public fun text(data: List<Int>): String? = data.dropLastWhile { it == 0 }
        .takeIf { bytes -> bytes.all { it in 0x20..0x7E } }
        ?.joinToString("") { it.toChar().toString() }
        ?.trim()
        ?.ifEmpty { null }
}
