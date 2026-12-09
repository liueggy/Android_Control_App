package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.protocol.C50cProtocol
import com.example.protocol.ConnectionMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.chassisDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "c50c_chassis_prefs"
)

data class SavedChassisConfig(
    val mode: ConnectionMode = ConnectionMode.BLE,
    val nxAddress: String = C50cProtocol.DEFAULT_NX_ADDRESS,
    val nxToken: String = "",
    val nxOrigin: String = "",
    val maxV: Int = C50cProtocol.DEFAULT_MAX_V,
    val maxW: Int = C50cProtocol.DEFAULT_MAX_W,
    val useJoystick: Boolean = false
)

class ChassisPreferences(private val context: Context) {
    private object Keys {
        val MODE = stringPreferencesKey("mode")
        val NX_ADDRESS = stringPreferencesKey("nx_address")
        val NX_TOKEN = stringPreferencesKey("nx_token")
        val NX_ORIGIN = stringPreferencesKey("nx_origin")
        val MAX_V = intPreferencesKey("max_v")
        val MAX_W = intPreferencesKey("max_w")
        val USE_JOYSTICK = booleanPreferencesKey("use_joystick")
    }

    val configFlow: Flow<SavedChassisConfig> = context.chassisDataStore.data.map { prefs ->
        val mode = when (prefs[Keys.MODE]) {
            ConnectionMode.NX.name -> ConnectionMode.NX
            else -> ConnectionMode.BLE
        }
        SavedChassisConfig(
            mode = mode,
            nxAddress = prefs[Keys.NX_ADDRESS] ?: C50cProtocol.DEFAULT_NX_ADDRESS,
            nxToken = prefs[Keys.NX_TOKEN] ?: "",
            nxOrigin = prefs[Keys.NX_ORIGIN] ?: "",
            maxV = (prefs[Keys.MAX_V] ?: C50cProtocol.DEFAULT_MAX_V)
                .coerceIn(C50cProtocol.MIN_V, C50cProtocol.MAX_V),
            maxW = (prefs[Keys.MAX_W] ?: C50cProtocol.DEFAULT_MAX_W)
                .coerceIn(C50cProtocol.MIN_W, C50cProtocol.MAX_W),
            useJoystick = prefs[Keys.USE_JOYSTICK] ?: false
        )
    }

    suspend fun saveMode(mode: ConnectionMode) {
        context.chassisDataStore.edit { it[Keys.MODE] = mode.name }
    }

    suspend fun saveNxCredentials(address: String, token: String, origin: String) {
        context.chassisDataStore.edit {
            it[Keys.NX_ADDRESS] = address
            it[Keys.NX_TOKEN] = token
            it[Keys.NX_ORIGIN] = origin
        }
    }

    suspend fun saveLimits(maxV: Int, maxW: Int) {
        context.chassisDataStore.edit {
            it[Keys.MAX_V] = maxV.coerceIn(C50cProtocol.MIN_V, C50cProtocol.MAX_V)
            it[Keys.MAX_W] = maxW.coerceIn(C50cProtocol.MIN_W, C50cProtocol.MAX_W)
        }
    }

    suspend fun saveUseJoystick(useJoystick: Boolean) {
        context.chassisDataStore.edit { it[Keys.USE_JOYSTICK] = useJoystick }
    }
}
