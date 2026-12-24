package com.myhealthappcar.telemetry

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import com.myhealthappcar.MainActivity
import com.myhealthappcar.R

/**
 * Mantiene viva la app con la pantalla apagada mientras hay un viaje en marcha y anota la ubicacion si hay permiso. La
 * conversacion con el coche sigue en el ViewModel: aqui no se habla con el adaptador.
 */
class TripService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var locating = false
    private val onLocation = LocationListenerCompat { recordLocation(it) }

    /** El bloqueo caduca solo si el servicio muere sin soltarlo; mientras viva, se renueva. */
    private val renewWakeLock = object : Runnable {
        override fun run() {
            wakeLock?.acquire(WAKE_LOCK_MS)
            handler.postDelayed(this, WAKE_LOCK_MS / 2)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyHealthAppCar:viaje").apply {
                setReferenceCounted(false)
            }
            renewWakeLock.run()
        }
        startLocation()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(renewWakeLock)
        wakeLock?.release()
        wakeLock = null
        if (locating) getSystemService(LocationManager::class.java).removeUpdates(onLocation)
        super.onDestroy()
    }

    private fun granted(permission: String): Boolean = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun goForeground(): Boolean {
        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canLocate()) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        // Si Android no deja usar la ubicacion en este momento, el viaje se graba igualmente sin ella.
        return tryForeground(device or location) || (location != 0 && tryForeground(device))
    }

    private fun tryForeground(type: Int): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }

    private fun canLocate(): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun startLocation() {
        if (locating || !canLocate()) return
        val manager = getSystemService(LocationManager::class.java)
        val available = manager.allProviders
        val provider = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in available ->
                LocationManager.FUSED_PROVIDER
            granted(Manifest.permission.ACCESS_FINE_LOCATION) && LocationManager.GPS_PROVIDER in available ->
                LocationManager.GPS_PROVIDER
            LocationManager.NETWORK_PROVIDER in available -> LocationManager.NETWORK_PROVIDER
            else -> return
        }
        try {
            // Con la calidad por defecto (equilibrada) Android puede no encender el GPS.
            val request = LocationRequestCompat.Builder(LOCATION_INTERVAL_MS)
                .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
                .build()
            LocationManagerCompat.requestLocationUpdates(manager, provider, request, onLocation, Looper.getMainLooper())
            locating = true
        } catch (_: SecurityException) {
            // El permiso se acaba de retirar: el viaje sigue sin ubicacion.
        }
    }

    private fun recordLocation(location: Location) {
        val data = linkedMapOf<String, Any?>("lat" to location.latitude, "lon" to location.longitude)
        if (location.hasAccuracy()) data["accuracy_m"] = location.accuracy
        if (location.hasSpeed()) data["speed_mps"] = location.speed
        if (location.hasBearing()) data["bearing_deg"] = location.bearing
        if (location.hasAltitude()) data["altitude_m"] = location.altitude
        TripTelemetry.get(this).record("location", data)
    }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_trip)
        .setContentTitle(getString(R.string.trip_notification_title))
        .setContentText(getString(R.string.trip_notification_text))
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()
        .also {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.trip_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }

    companion object {
        private const val CHANNEL_ID = "viaje"
        private const val NOTIFICATION_ID = 1
        private const val WAKE_LOCK_MS = 600_000L
        private const val LOCATION_INTERVAL_MS = 1_000L

        /** Se llama con la app en pantalla. Si Android no deja arrancarlo, el viaje se graba solo con la app abierta. */
        fun start(context: Context) {
            try {
                context.startService(Intent(context, TripService::class.java))
            } catch (_: IllegalStateException) {
                // App en segundo plano: no se permite arrancar un servicio.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TripService::class.java))
        }
    }
}
