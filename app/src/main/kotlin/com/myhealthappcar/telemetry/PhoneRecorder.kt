package com.myhealthappcar.telemetry

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.TelephonyManager
import java.util.TimeZone

/** Null si [read] falla: un dato del movil que algun fabricante no sirva bien no debe cortar el viaje. */
internal inline fun <T> readOrNull(read: () -> T): T? = try {
    read()
} catch (_: RuntimeException) {
    null
}

/**
 * Lo que aporta el movil al viaje: sus sensores de movimiento y ambiente, y cada poco la bateria, la temperatura y la
 * red. Lo arranca y lo para [TripService]: sin un servicio en primer plano Android deja de entregar los sensores con la
 * pantalla apagada (https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview).
 *
 * No usa el microfono ni la camara, ni anota redes wifi o aparatos Bluetooth de alrededor.
 */
internal class PhoneRecorder(private val context: Context, private val record: (String, Map<String, Any?>) -> Unit) :
    SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val batcher = SensorBatcher()
    private var thread: HandlerThread? = null

    private class Channel(val type: Int, val name: String, val unit: String, val periodMicros: Int)

    fun start() {
        if (thread != null) return
        val worker = HandlerThread("viaje-sensores").also { it.start() }
        thread = worker
        val handler = Handler(worker.looper)
        readOrNull { deviceData() }?.let { record("device", it) }
        for (channel in CHANNELS) {
            readOrNull {
                sensors.getDefaultSensor(channel.type)?.let { sensors.registerListener(this, it, channel.periodMicros, handler) }
            }
        }
        handler.postDelayed(
            object : Runnable {
                override fun run() {
                    flush()
                    handler.postDelayed(this, FLUSH_MS)
                }
            },
            FLUSH_MS,
        )
        handler.post(
            object : Runnable {
                override fun run() {
                    record("phone", phoneData())
                    handler.postDelayed(this, PHONE_MS)
                }
            },
        )
    }

    /** El viaje ya esta cerrado: los ultimos segundos sin anotar se descartan para que no caigan en el siguiente. */
    fun stop() {
        sensors.unregisterListener(this)
        thread?.quit()
        thread = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val channel = CHANNELS.firstOrNull { it.type == event.sensor.type } ?: return
        batcher.add(channel.name, channel.unit, event.timestamp, event.values)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun flush() {
        val bootMillis = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        for (data in batcher.drain(bootMillis)) record("sensor", data)
    }

    private fun deviceData(): Map<String, Any?> = linkedMapOf(
        "manufacturer" to Build.MANUFACTURER,
        "model" to Build.MODEL,
        "android" to Build.VERSION.RELEASE,
        "sdk" to Build.VERSION.SDK_INT,
        "timezone" to TimeZone.getDefault().id,
        "sensors" to CHANNELS.mapNotNull { channel ->
            sensors.getDefaultSensor(channel.type)?.let {
                linkedMapOf(
                    "sensor" to channel.name,
                    "unit" to channel.unit,
                    "name" to it.name,
                    "vendor" to it.vendor,
                    "resolution" to it.resolution,
                    "max_range" to it.maximumRange,
                    "min_delay_us" to it.minDelay,
                    "period_us" to channel.periodMicros,
                )
            }
        },
    )

    private fun phoneData(): Map<String, Any?> {
        val power = context.getSystemService(PowerManager::class.java)
        return linkedMapOf(
            "battery" to readOrNull { batteryData() },
            "screen_on" to readOrNull { power.isInteractive },
            "power_save" to readOrNull { power.isPowerSaveMode },
            "thermal_status" to readOrNull {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power.currentThermalStatus else null
            },
            "thermal_headroom" to readOrNull {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) power.getThermalHeadroom(0) else null
            },
            "network" to readOrNull { networkData() },
            "cell" to readOrNull { cellData() },
        )
    }

    private fun batteryData(): Map<String, Any?> {
        val battery = context.getSystemService(BatteryManager::class.java)
        val state: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun extra(name: String): Int? = state?.getIntExtra(name, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
        // Integer.MIN_VALUE (o 0 en aplicaciones antiguas) significa "no disponible".
        fun property(id: Int): Int? = battery.getIntProperty(id).takeIf { it != Int.MIN_VALUE }
        return linkedMapOf(
            "level_pct" to property(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            "temperature_c" to extra(BatteryManager.EXTRA_TEMPERATURE)?.let { it / 10.0 },
            "voltage_mv" to extra(BatteryManager.EXTRA_VOLTAGE),
            "current_ua" to property(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            "status" to extra(BatteryManager.EXTRA_STATUS),
            "health" to extra(BatteryManager.EXTRA_HEALTH),
            "plugged" to extra(BatteryManager.EXTRA_PLUGGED),
        )
    }

    private fun networkData(): Map<String, Any?>? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return null
        return linkedMapOf(
            "transports" to TRANSPORTS.filter { network.hasTransport(it.key) }.map { it.value },
            "validated" to network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            "metered" to !network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            "down_kbps" to network.linkDownstreamBandwidthKbps,
            "up_kbps" to network.linkUpstreamBandwidthKbps,
        )
    }

    private fun cellData(): Map<String, Any?>? {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return null
        val phone = context.getSystemService(TelephonyManager::class.java)
        val signal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) phone.signalStrength else null
        return linkedMapOf(
            "operator" to phone.networkOperatorName,
            "roaming" to phone.isNetworkRoaming,
            "level" to signal?.level,
            "signals" to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                signal?.cellSignalStrengths?.map {
                    linkedMapOf(
                        "tech" to it.javaClass.simpleName.removePrefix("CellSignalStrength"),
                        "dbm" to it.dbm,
                        "level" to it.level,
                    )
                }
            } else {
                null
            },
        )
    }

    private companion object {
        const val FLUSH_MS = 5_000L
        const val PHONE_MS = 10_000L

        /** 50 Hz para lo que describe la conduccion; Android admite hasta 200 Hz sin permiso adicional. */
        const val FAST_US = 20_000
        const val SLOW_US = 100_000
        const val AMBIENT_US = 1_000_000

        /** Los sensores que no tenga el movil se saltan. Unidades: documentacion de `SensorEvent.values`. */
        val CHANNELS = listOf(
            Channel(Sensor.TYPE_ACCELEROMETER, "accelerometer", "m/s2", FAST_US),
            Channel(Sensor.TYPE_GYROSCOPE, "gyroscope", "rad/s", FAST_US),
            Channel(Sensor.TYPE_LINEAR_ACCELERATION, "linear_acceleration", "m/s2", FAST_US),
            Channel(Sensor.TYPE_GRAVITY, "gravity", "m/s2", SLOW_US),
            Channel(Sensor.TYPE_ROTATION_VECTOR, "rotation_vector", "", SLOW_US),
            Channel(Sensor.TYPE_GAME_ROTATION_VECTOR, "game_rotation_vector", "", SLOW_US),
            Channel(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR, "geomagnetic_rotation_vector", "", SLOW_US),
            Channel(Sensor.TYPE_MAGNETIC_FIELD, "magnetic_field", "uT", SLOW_US),
            Channel(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, "magnetic_field_uncalibrated", "uT", SLOW_US),
            Channel(Sensor.TYPE_GYROSCOPE_UNCALIBRATED, "gyroscope_uncalibrated", "rad/s", SLOW_US),
            Channel(Sensor.TYPE_PRESSURE, "pressure", "hPa", SLOW_US),
            Channel(Sensor.TYPE_LIGHT, "light", "lx", AMBIENT_US),
            Channel(Sensor.TYPE_PROXIMITY, "proximity", "cm", AMBIENT_US),
            Channel(Sensor.TYPE_AMBIENT_TEMPERATURE, "ambient_temperature", "C", AMBIENT_US),
            Channel(Sensor.TYPE_RELATIVE_HUMIDITY, "relative_humidity", "%", AMBIENT_US),
        )

        val TRANSPORTS = mapOf(
            NetworkCapabilities.TRANSPORT_CELLULAR to "cellular",
            NetworkCapabilities.TRANSPORT_WIFI to "wifi",
            NetworkCapabilities.TRANSPORT_VPN to "vpn",
            NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet",
        )
    }
}
