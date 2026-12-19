package com.flexnote.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flexnote.core.domain.input.EraserActivationMode
import com.flexnote.core.domain.input.StylusShortcutAction
import com.flexnote.core.domain.input.StylusShortcutConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.stylusDataStore: DataStore<Preferences> by preferencesDataStore(name = "stylus_preferences")

/**
 * Local-first DataStore repository persisting user stylus hardware button and OEM key mappings.
 */
class StylusPreferencesRepository(private val context: Context) {

    val config: Flow<StylusShortcutConfig> = context.stylusDataStore.data.map { prefs ->
        StylusShortcutConfig(
            primaryButtonAction = prefs[KEY_PRIMARY_ACTION]
                ?.let { runCatching { StylusShortcutAction.valueOf(it) }.getOrNull() }
                ?: StylusShortcutAction.SWITCH_TO_ERASER,
            secondaryButtonAction = prefs[KEY_SECONDARY_ACTION]
                ?.let { runCatching { StylusShortcutAction.valueOf(it) }.getOrNull() }
                ?: StylusShortcutAction.SWITCH_TO_LAST_TOOL,
            customKeyCode = prefs[KEY_CUSTOM_KEY_CODE]?.takeIf { it >= 0 },
            customKeyAction = prefs[KEY_CUSTOM_KEY_ACTION]
                ?.let { runCatching { StylusShortcutAction.valueOf(it) }.getOrNull() }
                ?: StylusShortcutAction.SWITCH_TO_ERASER,
            eraserMode = prefs[KEY_ERASER_MODE]
                ?.let { runCatching { EraserActivationMode.valueOf(it) }.getOrNull() }
                ?: EraserActivationMode.HOLD_MOMENTARY_OR_HOVER_TOGGLE,
            showFloatingFallbackPill = prefs[KEY_SHOW_FLOATING_PILL] ?: true,
        )
    }

    suspend fun updateConfig(config: StylusShortcutConfig) {
        context.stylusDataStore.edit { prefs ->
            prefs[KEY_PRIMARY_ACTION] = config.primaryButtonAction.name
            prefs[KEY_SECONDARY_ACTION] = config.secondaryButtonAction.name
            val customKey = config.customKeyCode
            if (customKey != null) {
                prefs[KEY_CUSTOM_KEY_CODE] = customKey
            } else {
                prefs.remove(KEY_CUSTOM_KEY_CODE)
            }
            prefs[KEY_CUSTOM_KEY_ACTION] = config.customKeyAction.name
            prefs[KEY_ERASER_MODE] = config.eraserMode.name
            prefs[KEY_SHOW_FLOATING_PILL] = config.showFloatingFallbackPill
        }
    }

    companion object {
        private val KEY_PRIMARY_ACTION = stringPreferencesKey("primary_button_action")
        private val KEY_SECONDARY_ACTION = stringPreferencesKey("secondary_button_action")
        private val KEY_CUSTOM_KEY_CODE = intPreferencesKey("custom_key_code")
        private val KEY_CUSTOM_KEY_ACTION = stringPreferencesKey("custom_key_action")
        private val KEY_ERASER_MODE = stringPreferencesKey("eraser_activation_mode")
        private val KEY_SHOW_FLOATING_PILL = booleanPreferencesKey("show_floating_fallback_pill")
    }
}
