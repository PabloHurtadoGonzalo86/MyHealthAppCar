package com.myhealthappcar.telemetry

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.myhealthappcar.MainActivity
import com.myhealthappcar.R

/**
 * Mantiene viva la app con la pantalla apagada durante un viaje y anota lo que aporta el propio movil: la ubicacion, si
 * hay permiso, y los sensores. La conversacion con el coche sigue en el ViewModel: aqui no se habla con el adaptador.
 */
class TripService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val location by lazy { LocationRecorder(this, TripTelemetry.get(this)::record) }
    private val phone by lazy { PhoneRecorder(this, TripTelemetry.get(this)::record) }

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
        location.start()
        phone.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(renewWakeLock)
        wakeLock?.release()
        wakeLock = null
        location.stop()
        phone.stop()
        super.onDestroy()
    }

    private fun goForeground(): Boolean {
        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        val located = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && locationAccess() != LocationAccess.NO_PERMISSION) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        // Si Android no deja usar la ubicacion en este momento, el viaje se graba igualmente sin ella.
        return tryForeground(device or located) || (located != 0 && tryForeground(device))
    }

    private fun tryForeground(type: Int): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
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

        /** Se llama con la app en pantalla; si ya esta en marcha, recoge los permisos recien concedidos. Si Android no deja arrancarlo, el viaje se graba solo con la app abierta. */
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
