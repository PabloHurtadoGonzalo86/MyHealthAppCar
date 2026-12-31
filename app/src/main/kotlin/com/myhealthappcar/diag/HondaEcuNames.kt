package com.myhealthappcar.diag

/** Sistemas que el OBD-II estandar no consulta; el auto-escaneo los lista como «No verificado». */
enum class UnverifiedSystem(val label: String) {
    FRENOS_ABS("Frenos y ABS"),
    AIRBAGS_SRS("Airbags SRS"),
    CARROCERIA("Carrocería"),
    CUADRO("Cuadro de instrumentos"),
    CLIMATIZACION("Climatización"),
    ASISTENCIA("Asistencia a la conducción"),
}

/** Nombre posible de una centralita. [replaces] es la fila «No verificado» que deja de listarse cuando aparece. */
data class PossibleEcu(val name: String, val replaces: UnverifiedSystem? = null)

/**
 * Direcciones de diagnostico que opendbc (https://github.com/commaai/opendbc, licencia MIT, commit
 * dfc2b59919384371df3ae7fcd931f86515ea9c77, `opendbc/car/honda/values.py` y `fingerprints.py`) lista para OTROS Honda.
 * Ninguna esta confirmada para este coche: por eso el nombre siempre empieza por «Posible».
 *
 * La B3 sale de un comentario de `values.py`: en un Civic la camara contesta en B0 y en B3. La E5 no esta en opendbc: el
 * coche real da ahi una referencia de pieza 1C801, y 1C800 es el convertidor de 12 V de otros hibridos Honda
 * (https://www.hondapartsnow.com/genuine/honda~converter~12v~1c800-5k1-n03.html). La ED tampoco: da una referencia 38898 y la
 * EF una 38897, que en el boletin 24-063 de Honda (Civic 2024 de EE. UU.) son «CANGW Internal» y «CAN-Gateway», las dos de la
 * pasarela (https://static.nhtsa.gov/odi/tsbs/2024/MC-11000275-0001.pdf).
 */
object HondaEcuNames {
    private val BY_ADDRESS: Map<Int, PossibleEcu> = mapOf(
        0x10 to PossibleEcu("Posible: motor (PGM-FI)"),
        0x0B to PossibleEcu("Posible: selector de marchas"),
        0x1E to PossibleEcu("Posible: transmisión"),
        0x28 to PossibleEcu("Posible: frenos (VSA)", UnverifiedSystem.FRENOS_ABS),
        0x2B to PossibleEcu("Posible: servofreno eléctrico"),
        0x30 to PossibleEcu("Posible: dirección (EPS)"),
        0x53 to PossibleEcu("Posible: airbags (SRS)", UnverifiedSystem.AIRBAGS_SRS),
        0x60 to PossibleEcu("Posible: cuadro", UnverifiedSystem.CUADRO),
        0x61 to PossibleEcu("Posible: head-up display"),
        0xB0 to PossibleEcu("Posible: radar delantero", UnverifiedSystem.ASISTENCIA),
        0xB3 to PossibleEcu("Posible: cámara delantera (B3)"),
        0xB5 to PossibleEcu("Posible: cámara delantera", UnverifiedSystem.ASISTENCIA),
        0xE5 to PossibleEcu("Posible: convertidor de 12 V"),
        0xED to PossibleEcu("Posible: pasarela, parte interna"),
        0xEF to PossibleEcu("Posible: pasarela (gateway)"),
    )

    /** Las direcciones con nombre propuesto, en el orden de la lista. */
    val addresses: Set<Int> get() = BY_ADDRESS.keys

    /** Parte fija de un identificador fisico de peticion de 29 bits: `18 DA <destino> F1`. */
    private const val PHYSICAL_REQUEST = 0x18DA00F1
    private val FIXED_BITS = 0xFFFF00FF.toInt()

    /** El nombre posible de la centralita a la que se dirige [requestId]; null si no se puede proponer ninguno. */
    fun forRequestId(requestId: Int): PossibleEcu? {
        if (requestId and FIXED_BITS != PHYSICAL_REQUEST) return null
        return BY_ADDRESS[(requestId shr 8) and 0xFF]
    }
}
