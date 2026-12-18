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

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Ajustes de la app: modo demo (por defecto activo) y direccion del ultimo adaptador elegido. */
data class Settings(
    val demoMode: Boolean = true,
    val lastAdapterAddress: String? = null,
    /** Nombre de `AdapterKind` del ultimo adaptador (decide BLE o SPP al reconectar). */
    val lastAdapterKind: String? = null,
)

/** Persistencia local con DataStore Preferences. No guarda datos del coche ni identificadores personales. */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    val settings: Flow<Settings> = store.data.catch { error ->
        // Si el fichero no se puede leer se usan los valores por defecto (modo demo) en vez de tumbar la app.
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { prefs ->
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

    private companion object {
        val DEMO_MODE = booleanPreferencesKey("demo_mode")
        val LAST_ADAPTER = stringPreferencesKey("last_adapter_address")
        val LAST_ADAPTER_KIND = stringPreferencesKey("last_adapter_kind")
    }
}
