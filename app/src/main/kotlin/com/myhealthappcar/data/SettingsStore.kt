package com.myhealthappcar.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Ajustes de la app: modo demo (por defecto activo) y direccion del ultimo adaptador elegido. */
data class Settings(
    val demoMode: Boolean = true,
    val lastAdapterAddress: String? = null,
    /** Nombre de `AdapterKind` del ultimo adaptador (decide BLE o SPP al reconectar). */
    val lastAdapterKind: String? = null,
)

/**
 * Persistencia local con DataStore Preferences. No guarda datos del coche. El enlace del servidor lleva un token: se
 * queda en el almacenamiento privado de la app, que no entra en las copias de seguridad.
 */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    private val safePreferences: Flow<Preferences> = store.data.catch { error ->
        // Si el fichero no se puede leer se usan los valores por defecto (modo demo) en vez de tumbar la app.
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val settings: Flow<Settings> = safePreferences.map { prefs ->
        Settings(
            demoMode = prefs[DEMO_MODE] ?: true,
            lastAdapterAddress = prefs[LAST_ADAPTER],
            lastAdapterKind = prefs[LAST_ADAPTER_KIND],
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setDemoMode(enabled: Boolean) {
        store.edit { it[DEMO_MODE] = enabled }
    }

    suspend fun setLastAdapter(address: String, kind: String) {
        store.edit {
            it[LAST_ADAPTER] = address
            it[LAST_ADAPTER_KIND] = kind
        }
    }

    /** Enlace `https://host/ruta#token` del servidor de viajes; null si no se ha configurado. */
    suspend fun telemetryLink(): String? = safePreferences.first()[TELEMETRY_LINK]

    suspend fun setTelemetryLink(link: String) {
        store.edit { it[TELEMETRY_LINK] = link }
    }

    /** Identificador aleatorio de esta instalacion; se crea la primera vez que hace falta. */
    suspend fun deviceId(): String {
        val saved = store.edit { prefs ->
            if (prefs[DEVICE_ID] == null) prefs[DEVICE_ID] = UUID.randomUUID().toString()
        }
        return checkNotNull(saved[DEVICE_ID])
    }

    private companion object {
        val DEMO_MODE = booleanPreferencesKey("demo_mode")
        val LAST_ADAPTER = stringPreferencesKey("last_adapter_address")
        val TELEMETRY_LINK = stringPreferencesKey("telemetry_link")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val LAST_ADAPTER_KIND = stringPreferencesKey("last_adapter_kind")
    }
}
