package com.myhealthappcar.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat

/** Si la ubicacion se puede grabar y, si no, que lo impide. */
enum class LocationAccess { PRECISE, APPROXIMATE, NO_PERMISSION, TURNED_OFF }

internal fun Context.locationAccess(): LocationAccess {
    fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
    return when {
        !fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationAccess.NO_PERMISSION
        !LocationManagerCompat.isLocationEnabled(getSystemService(LocationManager::class.java)) -> LocationAccess.TURNED_OFF
        fine -> LocationAccess.PRECISE
        else -> LocationAccess.APPROXIMATE
    }
}

/** Anota la posicion una vez por segundo y, cada poco, los satelites que ve el movil. */
internal class LocationRecorder(private val context: Context, private val record: (String, Map<String, Any?>) -> Unit) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val onLocation = LocationListenerCompat { location ->
        readOrNull { locationData(location) }?.let { record("location", it) }
    }
    private var locating = false
    private var watchingSatellites = false
    private var lastSatellites = 0L

    private val onSatellites = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSatellites < SATELLITES_MS) return
            lastSatellites = now
            readOrNull { satellitesData(status) }?.let { record("gnss", it) }
        }
    }

    /** Se puede llamar otra vez en marcha: lo que ya funciona sigue y lo que faltaba por un permiso empieza. */
    fun start() {
        val access = context.locationAccess()
        if (access == LocationAccess.NO_PERMISSION) return
        val precise = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        try {
            if (!locating) locating = requestLocation(precise)
            if (!watchingSatellites && precise) {
                watchingSatellites = manager.registerGnssStatusCallback(onSatellites, Handler(Looper.getMainLooper()))
            }
        } catch (_: SecurityException) {
            // El permiso se acaba de retirar: el viaje sigue sin ubicacion.
        }
    }

    fun stop() {
        if (locating) manager.removeUpdates(onLocation)
        if (watchingSatellites) manager.unregisterGnssStatusCallback(onSatellites)
        locating = false
        watchingSatellites = false
    }

    // Quien llama ya ha comprobado el permiso y recoge la SecurityException.
    @SuppressLint("MissingPermission")
    private fun requestLocation(precise: Boolean): Boolean {
        val available = manager.allProviders
        val provider = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in available ->
                LocationManager.FUSED_PROVIDER
            precise && LocationManager.GPS_PROVIDER in available -> LocationManager.GPS_PROVIDER
            LocationManager.NETWORK_PROVIDER in available -> LocationManager.NETWORK_PROVIDER
            else -> return false
        }
        // Con la calidad por defecto (equilibrada) Android puede no encender el GPS.
        val request = LocationRequestCompat.Builder(LOCATION_INTERVAL_MS)
            .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .build()
        LocationManagerCompat.requestLocationUpdates(manager, provider, request, onLocation, Looper.getMainLooper())
        return true
    }

    private fun locationData(location: Location): Map<String, Any?> {
        val data = linkedMapOf<String, Any?>("lat" to location.latitude, "lon" to location.longitude)
        if (location.hasAccuracy()) data["accuracy_m"] = location.accuracy
        if (location.hasSpeed()) data["speed_mps"] = location.speed
        if (location.hasSpeedAccuracy()) data["speed_accuracy_mps"] = location.speedAccuracyMetersPerSecond
        if (location.hasBearing()) data["bearing_deg"] = location.bearing
        if (location.hasBearingAccuracy()) data["bearing_accuracy_deg"] = location.bearingAccuracyDegrees
        if (location.hasAltitude()) data["altitude_m"] = location.altitude
        if (location.hasVerticalAccuracy()) data["altitude_accuracy_m"] = location.verticalAccuracyMeters
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude()) {
            data["altitude_msl_m"] = location.mslAltitudeMeters
        }
        data["provider"] = location.provider
        data["fix_ms"] = location.time
        return data
    }

    private fun satellitesData(status: GnssStatus): Map<String, Any?> {
        val indices = 0 until status.satelliteCount
        return linkedMapOf(
            "visible" to status.satelliteCount,
            "used" to indices.count { status.usedInFix(it) },
            "satellites" to indices.map {
                linkedMapOf(
                    "constellation" to status.getConstellationType(it),
                    "svid" to status.getSvid(it),
                    "cn0_dbhz" to status.getCn0DbHz(it),
                    "elevation_deg" to status.getElevationDegrees(it),
                    "azimuth_deg" to status.getAzimuthDegrees(it),
                    "carrier_hz" to if (status.hasCarrierFrequencyHz(it)) status.getCarrierFrequencyHz(it) else null,
                    "used" to status.usedInFix(it),
                )
            },
        )
    }

    private companion object {
        const val LOCATION_INTERVAL_MS = 1_000L
        const val SATELLITES_MS = 5_000L
    }
}
