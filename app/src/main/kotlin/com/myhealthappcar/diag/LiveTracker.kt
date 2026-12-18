package com.myhealthappcar.diag

import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.ui.model.EnVivoUiState
import com.myhealthappcar.ui.model.LiveReading
import java.text.NumberFormat
import java.util.Locale

/** Un valor en vivo que la app sabe mostrar. [min]/[max] normalizan la sparkline (0..1). */
data class LiveSpec(val pid: Int, val label: String, val min: Double, val max: Double, val decimals: Int)

/**
 * PIDs en vivo que muestra la pestana "En vivo". Solo se piden los que el coche declara soportados (PID 00/20/40...).
 * Las formulas de decodificacion viven en el modulo `:obd` (SAE J1979); aqui solo hay etiquetas y rangos de dibujo.
 */
object LiveSpecs {
    const val PID_RPM = 0x0C
    const val PID_SPEED = 0x0D

    val all: List<LiveSpec> = listOf(
        LiveSpec(PID_RPM, "Régimen", 0.0, 6000.0, 0),
        LiveSpec(PID_SPEED, "Velocidad", 0.0, 200.0, 0),
        LiveSpec(0x05, "Refrigerante", -40.0, 130.0, 0),
        LiveSpec(0x5C, "Aceite motor", -40.0, 150.0, 0),
        LiveSpec(0x04, "Carga motor", 0.0, 100.0, 0),
        LiveSpec(0x11, "Acelerador", 0.0, 100.0, 0),
        LiveSpec(0x0F, "Aire de admisión", -40.0, 100.0, 0),
        LiveSpec(0x2F, "Combustible", 0.0, 100.0, 0),
        LiveSpec(0x42, "Tensión módulo", 0.0, 16.0, 1),
        LiveSpec(0x5B, "Batería híbrida", 0.0, 100.0, 0),
        LiveSpec(0x5E, "Consumo", 0.0, 20.0, 1),
        LiveSpec(0x10, "Caudal de aire", 0.0, 100.0, 1),
    )

    /** PIDs que se refrescan en cada ciclo (los relojes). */
    val fast: List<Int> = listOf(PID_RPM, PID_SPEED)
}

/**
 * Acumula las lecturas en vivo y el historico corto de cada una para la sparkline.
 * Una lectura que lleva mas de [maxAgeMillis] sin renovarse deja de mostrarse (el coche dejo de contestar ese PID):
 * un valor congelado no se presenta como actual. [clock] devuelve milisegundos y se inyecta para poder probarlo.
 * No es seguro entre hilos: lo usa una sola corrutina (el bucle de sondeo del ViewModel).
 */
class LiveTracker(
    private val historySize: Int = DEFAULT_HISTORY,
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val latest = LinkedHashMap<Int, PidReading>()
    private val updatedAt = HashMap<Int, Long>()
    private val history = HashMap<Int, ArrayDeque<Float>>()

    fun update(readings: Map<Int, PidReading>) {
        val now = clock()
        for ((pid, reading) in readings) {
            latest[pid] = reading
            updatedAt[pid] = now
            val spec = LiveSpecs.all.firstOrNull { it.pid == pid } ?: continue
            val samples = history.getOrPut(pid) { ArrayDeque() }
            samples.addLast(normalize(spec, reading.value))
            while (samples.size > historySize) samples.removeFirst()
        }
    }

    fun reset() {
        latest.clear()
        updatedAt.clear()
        history.clear()
    }

    /** La ultima lectura del PID, o null si no hay ninguna o ya caduco. */
    private fun fresh(pid: Int): PidReading? {
        val reading = latest[pid] ?: return null
        val age = clock() - (updatedAt[pid] ?: return null)
        return reading.takeIf { age <= maxAgeMillis }
    }

    fun toUiState(): EnVivoUiState {
        val readings = LiveSpecs.all
            .filter { it.pid != LiveSpecs.PID_RPM && it.pid != LiveSpecs.PID_SPEED }
            .mapNotNull { spec ->
                val reading = fresh(spec.pid) ?: return@mapNotNull null
                LiveReading(
                    label = spec.label,
                    value = format(reading.value, spec.decimals),
                    unit = reading.unit,
                    history = history[spec.pid].orEmpty().toList(),
                )
            }
        return EnVivoUiState(
            rpm = fresh(LiveSpecs.PID_RPM)?.value?.toInt(),
            speedKmh = fresh(LiveSpecs.PID_SPEED)?.value?.toInt(),
            readings = readings,
        )
    }

    companion object {
        const val DEFAULT_HISTORY = 30

        /**
         * Margen sobre una vuelta completa de la rotacion de PIDs lentos (2 por ciclo de ~0,5-1,5 s con ~10 PIDs:
         * unos 5-8 s en un adaptador lento). Un PID que no se renueva en este tiempo ya no contesta.
         */
        const val DEFAULT_MAX_AGE_MS = 20_000L

        fun normalize(spec: LiveSpec, value: Double): Float =
            ((value - spec.min) / (spec.max - spec.min)).coerceIn(0.0, 1.0).toFloat()

        /** Formato numerico es-ES: coma decimal, punto de millares. */
        fun format(value: Double, decimals: Int): String {
            val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("es-ES"))
            formatter.minimumFractionDigits = decimals
            formatter.maximumFractionDigits = decimals
            return formatter.format(value)
        }
    }
}
