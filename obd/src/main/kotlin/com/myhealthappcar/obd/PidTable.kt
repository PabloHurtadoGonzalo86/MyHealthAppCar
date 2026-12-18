package com.myhealthappcar.obd

/** One decodable mode 01 PID. [formula] receives the data bytes that follow the PID byte (A, B, C, D ...). */
internal class PidDefinition(
    val pid: Int,
    val name: String,
    val unit: String,
    val dataBytes: Int,
    val formula: (List<Int>) -> Double,
)

/**
 * SAE J1979 service 01 formulas, ONLY for PIDs whose formula was read in the Wikipedia article "OBD-II PIDs"
 * (https://en.wikipedia.org/wiki/OBD-II_PIDs, section "Service 01 - Show current data", raw wikitext read on 2026-12-18).
 * Letters A, B, C, D are the first, second, third, fourth data byte after the PID byte.
 *
 * | PID | Description                              | Bytes | Formula                      | Unit |
 * |-----|------------------------------------------|-------|------------------------------|------|
 * | 04  | Calculated engine load                   | 1     | 100/255 * A                  | %    |
 * | 05  | Engine coolant temperature               | 1     | A - 40                       | degC |
 * | 06  | Short term fuel trim, bank 1             | 1     | 100/128 * A - 100            | %    |
 * | 07  | Long term fuel trim, bank 1              | 1     | 100/128 * A - 100            | %    |
 * | 0B  | Intake manifold absolute pressure        | 1     | A                            | kPa  |
 * | 0C  | Engine speed                             | 2     | (256 A + B) / 4              | rpm  |
 * | 0D  | Vehicle speed                            | 1     | A                            | km/h |
 * | 0E  | Timing advance                           | 1     | A / 2 - 64                   | deg  |
 * | 0F  | Intake air temperature                   | 1     | A - 40                       | degC |
 * | 10  | Mass air flow rate                       | 2     | (256 A + B) / 100            | g/s  |
 * | 11  | Throttle position                        | 1     | 100/255 * A                  | %    |
 * | 1F  | Run time since engine start              | 2     | 256 A + B                    | s    |
 * | 21  | Distance traveled with MIL on            | 2     | 256 A + B                    | km   |
 * | 2F  | Fuel tank level input                    | 1     | 100/255 * A                  | %    |
 * | 31  | Distance traveled since codes cleared    | 2     | 256 A + B                    | km   |
 * | 33  | Absolute barometric pressure             | 1     | A                            | kPa  |
 * | 42  | Control module voltage                   | 2     | (256 A + B) / 1000           | V    |
 * | 45  | Relative throttle position               | 1     | 100/255 * A                  | %    |
 * | 46  | Ambient air temperature                  | 1     | A - 40                       | degC |
 * | 4D  | Time run with MIL on                     | 2     | 256 A + B                    | min  |
 * | 4E  | Time since trouble codes cleared         | 2     | 256 A + B                    | min  |
 * | 5A  | Relative accelerator pedal position      | 1     | 100/255 * A                  | %    |
 * | 5B  | Hybrid battery pack remaining life       | 1     | 100/255 * A                  | %    |
 * | 5C  | Engine oil temperature                   | 1     | A - 40                       | degC |
 * | 5E  | Engine fuel rate                         | 2     | (256 A + B) / 20             | L/h  |
 * | A6  | Odometer                                 | 4     | (A*2^24 + B*2^16 + C*2^8 + D)/10 | km |
 *
 * Notes on what is NOT verified:
 *  - Wikipedia's "Max value" column for PID 5E says 3212.75 while its own formula gives 3276.75 for FF FF; the formula is used.
 *  - What a given manufacturer puts in PID 5B ("remaining life", not necessarily a state of charge) and whether the
 *    Honda Jazz e:HEV answers it at all is unknown; the client only reports what the car answers.
 *  - PIDs that are not in this table are never decoded (readPid returns null for them).
 */
internal object PidTable {
    private fun percent255(a: Int): Double = 100.0 * a / 255.0
    private fun word(a: Int, b: Int): Int = 256 * a + b

    private val definitions: List<PidDefinition> = listOf(
        PidDefinition(0x04, "Carga calculada del motor", "%", 1) { percent255(it[0]) },
        PidDefinition(0x05, "Temperatura del refrigerante", "°C", 1) { it[0] - 40.0 },
        PidDefinition(0x06, "Corrección de combustible a corto plazo (banco 1)", "%", 1) { 100.0 / 128.0 * it[0] - 100.0 },
        PidDefinition(0x07, "Corrección de combustible a largo plazo (banco 1)", "%", 1) { 100.0 / 128.0 * it[0] - 100.0 },
        PidDefinition(0x0B, "Presión absoluta del colector de admisión", "kPa", 1) { it[0].toDouble() },
        PidDefinition(0x0C, "Régimen del motor", "rpm", 2) { word(it[0], it[1]) / 4.0 },
        PidDefinition(0x0D, "Velocidad del vehículo", "km/h", 1) { it[0].toDouble() },
        PidDefinition(0x0E, "Avance de encendido", "°", 1) { it[0] / 2.0 - 64.0 },
        PidDefinition(0x0F, "Temperatura del aire de admisión", "°C", 1) { it[0] - 40.0 },
        PidDefinition(0x10, "Caudal de aire (MAF)", "g/s", 2) { word(it[0], it[1]) / 100.0 },
        PidDefinition(0x11, "Posición del acelerador", "%", 1) { percent255(it[0]) },
        PidDefinition(0x1F, "Tiempo desde el arranque del motor", "s", 2) { word(it[0], it[1]).toDouble() },
        PidDefinition(0x21, "Distancia con el testigo MIL encendido", "km", 2) { word(it[0], it[1]).toDouble() },
        PidDefinition(0x2F, "Nivel de combustible", "%", 1) { percent255(it[0]) },
        PidDefinition(0x31, "Distancia desde el borrado de códigos", "km", 2) { word(it[0], it[1]).toDouble() },
        PidDefinition(0x33, "Presión barométrica absoluta", "kPa", 1) { it[0].toDouble() },
        PidDefinition(0x42, "Tensión del módulo de control", "V", 2) { word(it[0], it[1]) / 1000.0 },
        PidDefinition(0x45, "Posición relativa del acelerador", "%", 1) { percent255(it[0]) },
        PidDefinition(0x46, "Temperatura ambiente", "°C", 1) { it[0] - 40.0 },
        PidDefinition(0x4D, "Tiempo con el testigo MIL encendido", "min", 2) { word(it[0], it[1]).toDouble() },
        PidDefinition(0x4E, "Tiempo desde el borrado de códigos", "min", 2) { word(it[0], it[1]).toDouble() },
        PidDefinition(0x5A, "Posición relativa del pedal del acelerador", "%", 1) { percent255(it[0]) },
        PidDefinition(0x5B, "Vida restante de la batería híbrida", "%", 1) { percent255(it[0]) },
        PidDefinition(0x5C, "Temperatura del aceite del motor", "°C", 1) { it[0] - 40.0 },
        PidDefinition(0x5E, "Consumo de combustible del motor", "L/h", 2) { word(it[0], it[1]) / 20.0 },
        PidDefinition(
            0xA6, "Cuentakilómetros", "km", 4,
        ) { (it[0].toLong() * 16_777_216L + it[1] * 65_536L + it[2] * 256L + it[3]) / 10.0 },
    )

    private val byPid: Map<Int, PidDefinition> = definitions.associateBy { it.pid }

    /** PIDs this client can decode. */
    val knownPids: Set<Int> get() = byPid.keys

    fun definition(pid: Int): PidDefinition? = byPid[pid]

    /** Decodes the data bytes that follow the PID byte, or returns null when the PID is unknown or [data] is too short. */
    fun decode(pid: Int, data: List<Int>): PidReading? {
        val definition = byPid[pid] ?: return null
        if (data.size < definition.dataBytes) return null
        return PidReading(pid, definition.name, definition.formula(data), definition.unit)
    }

    /**
     * Decodes a "PIDs supported" bitmap (mode 01 PIDs 00, 20, 40, 60, 80, A0, C0): 4 data bytes, most significant bit =
     * PID base+1, least significant bit of the last byte = PID base+0x20 (Wikipedia "Service 01 PID 00"). The bit for
     * base+0x20 tells whether the next bitmap PID is itself supported, so it is part of the result.
     */
    fun decodeSupportedBitmap(base: Int, data: List<Int>): Set<Int> {
        if (data.size < 4) return emptySet()
        val result = LinkedHashSet<Int>()
        for (i in 0 until 32) {
            val bit = 7 - (i % 8)
            if ((data[i / 8] shr bit) and 1 == 1) result += base + i + 1
        }
        return result
    }
}
