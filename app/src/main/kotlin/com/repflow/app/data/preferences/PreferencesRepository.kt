package com.repflow.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.repflow.workout.model.HoldSecondMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class Appearance { SYSTEM, LIGHT, DARK }
data class UserPreferences(val appearance: Appearance = Appearance.SYSTEM, val voiceEnabled: Boolean = true, val holdSecondMode: HoldSecondMode = HoldSecondMode.TICKS, val hapticsEnabled: Boolean = false, val keepScreenAwake: Boolean = true, val preferredLocalVoice: String? = null)
interface PreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setPlayback(value: UserPreferences)
    suspend fun setAppearance(value: Appearance)
}
class DataStorePreferencesRepository(private val store: DataStore<Preferences>) : PreferencesRepository {
    override val preferences = store.data.map { p -> UserPreferences(
        appearance = p[THEME]?.let { Appearance.valueOf(it) } ?: Appearance.SYSTEM,
        voiceEnabled = p[VOICE] ?: true,
        holdSecondMode = p[SECONDS]?.let { HoldSecondMode.valueOf(it) } ?: HoldSecondMode.TICKS,
        hapticsEnabled = p[HAPTICS] ?: false, keepScreenAwake = p[AWAKE] ?: true, preferredLocalVoice = p[LOCAL_VOICE],
    ) }
    override suspend fun setPlayback(value: UserPreferences) { store.edit {
        it[VOICE] = value.voiceEnabled; it[SECONDS] = value.holdSecondMode.name
        it[HAPTICS] = value.hapticsEnabled; it[AWAKE] = value.keepScreenAwake
        if (value.preferredLocalVoice == null) it.remove(LOCAL_VOICE) else it[LOCAL_VOICE] = value.preferredLocalVoice
    } }
    override suspend fun setAppearance(value: Appearance) { store.edit { it[THEME] = value.name } }
    companion object {
        val THEME = stringPreferencesKey("appearance")
        val VOICE = booleanPreferencesKey("voice_enabled")
        val SECONDS = stringPreferencesKey("hold_second_mode")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val AWAKE = booleanPreferencesKey("keep_screen_awake")
        val LOCAL_VOICE = stringPreferencesKey("preferred_local_voice")
    }
}
