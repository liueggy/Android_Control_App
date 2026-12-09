package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.protocol.C50cProtocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.chassisDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "c50c_chassis_prefs"
)

data class SavedChassisConfig(
    val maxV: Int = C50cProtocol.DEFAULT_MAX_V,
    val maxW: Int = C50cProtocol.DEFAULT_MAX_W,
    val useJoystick: Boolean = false,
    val show3dPreview: Boolean = true,
    val reduceMotion: Boolean = false
)

class ChassisPreferences(private val context: Context) {
    private object Keys {
        val MAX_V = intPreferencesKey("max_v")
        val MAX_W = intPreferencesKey("max_w")
        val USE_JOYSTICK = booleanPreferencesKey("use_joystick")
        val SHOW_3D_PREVIEW = booleanPreferencesKey("show_3d_preview")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    }

    val configFlow: Flow<SavedChassisConfig> = context.chassisDataStore.data.map { prefs ->
        SavedChassisConfig(
            maxV = (prefs[Keys.MAX_V] ?: C50cProtocol.DEFAULT_MAX_V)
                .coerceIn(C50cProtocol.MIN_V, C50cProtocol.MAX_V),
            maxW = (prefs[Keys.MAX_W] ?: C50cProtocol.DEFAULT_MAX_W)
                .coerceIn(C50cProtocol.MIN_W, C50cProtocol.MAX_W),
            useJoystick = prefs[Keys.USE_JOYSTICK] ?: false,
            show3dPreview = prefs[Keys.SHOW_3D_PREVIEW] ?: true,
            reduceMotion = prefs[Keys.REDUCE_MOTION] ?: false
        )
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

    suspend fun saveShow3dPreview(show: Boolean) {
        context.chassisDataStore.edit { it[Keys.SHOW_3D_PREVIEW] = show }
    }

    suspend fun saveReduceMotion(reduce: Boolean) {
        context.chassisDataStore.edit { it[Keys.REDUCE_MOTION] = reduce }
    }
}
