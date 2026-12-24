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
 * Read in the same article on 2026-12-24, same columns:
 *
 * | PID   | Description                                   | Bytes | Formula                     | Unit |
 * |-------|-----------------------------------------------|-------|-----------------------------|------|
 * | 08/09 | Short / long term fuel trim, bank 2           | 1     | 100/128 * A - 100           | %    |
 * | 0A    | Fuel pressure (gauge)                         | 1     | 3 A                         | kPa  |
 * | 22    | Fuel rail pressure (relative to manifold)     | 2     | 0.079 (256 A + B)           | kPa  |
 * | 23    | Fuel rail gauge pressure                      | 2     | 10 (256 A + B)              | kPa  |
 * | 2C/2E | Commanded EGR / evaporative purge             | 1     | 100/255 * A                 | %    |
 * | 2D    | EGR error                                     | 1     | 100/128 * A - 100           | %    |
 * | 30    | Warm-ups since codes cleared                  | 1     | A                           |      |
 * | 32    | Evap. system vapor pressure                   | 2     | signed(AB) / 4              | Pa   |
 * | 3C-3F | Catalyst temperature (B1S1, B2S1, B1S2, B2S2) | 2     | (256 A + B) / 10 - 40       | degC |
 * | 43    | Absolute load value                           | 2     | 100/255 (256 A + B)         | %    |
 * | 44    | Commanded air-fuel equivalence ratio          | 2     | 2/65536 (256 A + B)         | lambda |
 * | 47-4C | Throttle B, C; pedal D, E, F; throttle actuator | 1   | 100/255 * A                 | %    |
 * | 52    | Ethanol fuel                                  | 1     | 100/255 * A                 | %    |
 * | 53    | Absolute evap system vapor pressure           | 2     | (256 A + B) / 200           | kPa  |
 * | 54    | Evap system vapor pressure                    | 2     | signed(AB)                  | Pa   |
 * | 59    | Fuel rail absolute pressure                   | 2     | 10 (256 A + B)              | kPa  |
 * | 5D    | Fuel injection timing                         | 2     | (256 A + B) / 128 - 210     | deg  |
 * | 61/62 | Driver's demand / actual engine torque        | 1     | A - 125                     | %    |
 * | 63    | Engine reference torque                       | 2     | 256 A + B                   | N m  |
 * | 8E    | Engine friction, percent torque               | 1     | A - 125                     | %    |
 * | A2    | Cylinder fuel rate                            | 2     | (256 A + B) / 32            | mg/stroke |
 *
 * PIDs with several values (see [decodeFields]):
 *
 * | PID   | Description                                   | Bytes | Formula                                             |
 * |-------|-----------------------------------------------|-------|-----------------------------------------------------|
 * | 14-1B | Oxygen sensor 1-8: voltage, short term trim   | 2     | A/200 V; 100/128 B - 100 % (B = FF: not used)       |
 * | 24-2B | Oxygen sensor 1-8: lambda, voltage            | 4     | 2/65536 (256 A + B); 8/65536 (256 C + D) V          |
 * | 34-3B | Oxygen sensor 1-8: lambda, current            | 4     | 2/65536 (256 A + B); (256 C + D)/256 - 128 mA       |
 * | 55-58 | Secondary oxygen sensor trims, two banks      | 2     | 100/128 A - 100 %; 100/128 B - 100 %                |
 * | 64    | Engine percent torque data, idle and 4 points | 5     | A..E - 125 %                                        |
 * | 66    | Mass air flow sensors A, B                    | 5     | A0, A1 = supported; (256 B + C)/32, (256 D + E)/32 g/s |
 * | 67/68 | Coolant / intake air temperature, 2 sensors   | 3     | A0, A1 = supported; B - 40, C - 40 degC             |
 * | A4    | Transmission actual gear ratio                | 4     | A1 = supported; (256 C + D) / 1000                  |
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
    private fun signedWord(a: Int, b: Int): Int = word(a, b).toShort().toInt()
    private fun trim128(a: Int): Double = 100.0 / 128.0 * a - 100.0
    private fun lambda(a: Int, b: Int): Double = 2.0 / 65536.0 * word(a, b)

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
        PidDefinition(0x08, "Corrección de combustible a corto plazo (banco 2)", "%", 1) { trim128(it[0]) },
        PidDefinition(0x09, "Corrección de combustible a largo plazo (banco 2)", "%", 1) { trim128(it[0]) },
        PidDefinition(0x0A, "Presión de combustible", "kPa", 1) { 3.0 * it[0] },
        PidDefinition(0x22, "Presión del raíl de combustible (relativa al colector)", "kPa", 2) { 0.079 * word(it[0], it[1]) },
        PidDefinition(0x23, "Presión manométrica del raíl de combustible", "kPa", 2) { 10.0 * word(it[0], it[1]) },
        PidDefinition(0x2C, "EGR solicitada", "%", 1) { percent255(it[0]) },
        PidDefinition(0x2D, "Error de EGR", "%", 1) { trim128(it[0]) },
        PidDefinition(0x2E, "Purga de vapores solicitada", "%", 1) { percent255(it[0]) },
        PidDefinition(0x30, "Calentamientos desde el borrado de códigos", "", 1) { it[0].toDouble() },
        PidDefinition(0x32, "Presión de vapores de combustible", "Pa", 2) { signedWord(it[0], it[1]) / 4.0 },
        PidDefinition(0x3C, "Temperatura del catalizador (banco 1, sensor 1)", "°C", 2) { word(it[0], it[1]) / 10.0 - 40.0 },
        PidDefinition(0x3D, "Temperatura del catalizador (banco 2, sensor 1)", "°C", 2) { word(it[0], it[1]) / 10.0 - 40.0 },
        PidDefinition(0x3E, "Temperatura del catalizador (banco 1, sensor 2)", "°C", 2) { word(it[0], it[1]) / 10.0 - 40.0 },
        PidDefinition(0x3F, "Temperatura del catalizador (banco 2, sensor 2)", "°C", 2) { word(it[0], it[1]) / 10.0 - 40.0 },
        PidDefinition(0x43, "Carga absoluta", "%", 2) { 100.0 * word(it[0], it[1]) / 255.0 },
        PidDefinition(0x44, "Lambda solicitada", "λ", 2) { lambda(it[0], it[1]) },
        PidDefinition(0x47, "Posición absoluta del acelerador B", "%", 1) { percent255(it[0]) },
        PidDefinition(0x48, "Posición absoluta del acelerador C", "%", 1) { percent255(it[0]) },
        PidDefinition(0x49, "Posición del pedal del acelerador D", "%", 1) { percent255(it[0]) },
        PidDefinition(0x4A, "Posición del pedal del acelerador E", "%", 1) { percent255(it[0]) },
        PidDefinition(0x4B, "Posición del pedal del acelerador F", "%", 1) { percent255(it[0]) },
        PidDefinition(0x4C, "Actuador de mariposa solicitado", "%", 1) { percent255(it[0]) },
        PidDefinition(0x52, "Etanol en el combustible", "%", 1) { percent255(it[0]) },
        PidDefinition(0x53, "Presión absoluta de vapores de combustible", "kPa", 2) { word(it[0], it[1]) / 200.0 },
        PidDefinition(0x54, "Presión de vapores de combustible (rango amplio)", "Pa", 2) { signedWord(it[0], it[1]).toDouble() },
        PidDefinition(0x59, "Presión absoluta del raíl de combustible", "kPa", 2) { 10.0 * word(it[0], it[1]) },
        PidDefinition(0x5D, "Avance de la inyección", "°", 2) { word(it[0], it[1]) / 128.0 - 210.0 },
        PidDefinition(0x61, "Par solicitado por el conductor", "%", 1) { it[0] - 125.0 },
        PidDefinition(0x62, "Par real del motor", "%", 1) { it[0] - 125.0 },
        PidDefinition(0x63, "Par de referencia del motor", "N·m", 2) { word(it[0], it[1]).toDouble() },
        PidDefinition(0x8E, "Par de fricción del motor", "%", 1) { it[0] - 125.0 },
        PidDefinition(0xA2, "Combustible por cilindro", "mg/carrera", 2) { word(it[0], it[1]) / 32.0 },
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
     * Every value of [pid]: the one of [decode], or the several of an oxygen sensor, a torque curve, a pair of sensors...
     * A value the car flags as not supported or not used is left out. Empty when the PID is unknown or [data] too short.
     */
    fun decodeFields(pid: Int, data: List<Int>): List<PidReading> {
        decode(pid, data)?.let { return listOf(it) }
        fun value(field: String, name: String, value: Double, unit: String) = PidReading(pid, name, value, unit, field)
        fun has(bytes: Int) = data.size >= bytes
        fun flagged(bit: Int) = (data[0] shr bit) and 1 == 1
        return when (pid) {
            in 0x14..0x1B -> if (!has(2)) emptyList() else listOfNotNull(
                value("voltage", "Sonda lambda ${pid - 0x13}: tensión", data[0] / 200.0, "V"),
                if (data[1] == 0xFF) null else value("trim", "Sonda lambda ${pid - 0x13}: corrección", trim128(data[1]), "%"),
            )
            in 0x24..0x2B -> if (!has(4)) emptyList() else listOf(
                value("lambda", "Sonda lambda ${pid - 0x23}: lambda", lambda(data[0], data[1]), "λ"),
                value("voltage", "Sonda lambda ${pid - 0x23}: tensión", 8.0 / 65536.0 * word(data[2], data[3]), "V"),
            )
            in 0x34..0x3B -> if (!has(4)) emptyList() else listOf(
                value("lambda", "Sonda lambda ${pid - 0x33}: lambda", lambda(data[0], data[1]), "λ"),
                value("current", "Sonda lambda ${pid - 0x33}: corriente", word(data[2], data[3]) / 256.0 - 128.0, "mA"),
            )
            in 0x55..0x58 -> if (!has(2)) emptyList() else {
                val firstBank = if (pid <= 0x56) 1 else 2
                listOf(firstBank to data[0], firstBank + 2 to data[1]).map { (bank, byte) ->
                    value("bank$bank", "Corrección de la sonda secundaria (banco $bank)", trim128(byte), "%")
                }
            }
            0x64 -> if (!has(5)) emptyList() else listOf("idle", "point1", "point2", "point3", "point4").mapIndexed { i, field ->
                value(field, "Curva de par del motor ($field)", data[i] - 125.0, "%")
            }
            0x66 -> if (!has(5)) emptyList() else listOf("a" to 0, "b" to 1).filter { flagged(it.second) }.map { (field, i) ->
                value(field, "Caudal de aire, sensor ${field.uppercase()}", word(data[1 + 2 * i], data[2 + 2 * i]) / 32.0, "g/s")
            }
            0x67, 0x68 -> if (!has(3)) emptyList() else listOf(0, 1).filter { flagged(it) }.map { i ->
                val what = if (pid == 0x67) "refrigerante" else "aire de admisión"
                value("sensor${i + 1}", "Temperatura del $what, sensor ${i + 1}", data[1 + i] - 40.0, "°C")
            }
            0xA4 -> if (!has(4) || !flagged(1)) emptyList() else listOf(
                value("ratio", "Relación de la marcha engranada", word(data[2], data[3]) / 1000.0, ""),
            )
            else -> emptyList()
        }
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
