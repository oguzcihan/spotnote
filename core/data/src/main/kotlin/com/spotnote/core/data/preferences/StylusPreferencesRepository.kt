package com.spotnote.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.spotnote.core.domain.input.EraserActivationMode
import com.spotnote.core.domain.input.PressureCalibrator
import com.spotnote.core.domain.input.StylusShortcutAction
import com.spotnote.core.domain.input.StylusShortcutConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.stylusDataStore: DataStore<Preferences> by preferencesDataStore(name = "stylus_preferences")

/**
 * Local-first DataStore repository persisting user stylus hardware button and OEM key mappings.
 */
class StylusPreferencesRepository(private val context: Context) {

    private val defaults = StylusShortcutConfig()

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
            showHoverPreview = prefs[KEY_SHOW_HOVER_PREVIEW] ?: defaults.showHoverPreview,
            scribbleToErase = prefs[KEY_SCRIBBLE_TO_ERASE] ?: defaults.scribbleToErase,
            squeezeAction = prefs.action(KEY_SQUEEZE_ACTION, defaults.squeezeAction),
            doubleTapAction = prefs.action(KEY_DOUBLE_TAP_ACTION, defaults.doubleTapAction),
            slideUpAction = prefs.action(KEY_SLIDE_UP_ACTION, defaults.slideUpAction),
            slideDownAction = prefs.action(KEY_SLIDE_DOWN_ACTION, defaults.slideDownAction),
        )
    }

    /** Raw pen pressure that counts as full, measured by the pressure calibration; null = not calibrated. */
    val calibratedFullPressure: Flow<Float?> = context.stylusDataStore.data.map { prefs ->
        prefs[KEY_FULL_PRESSURE]?.takeIf { it.isFinite() }?.let(PressureCalibrator::clampFullPressure)
    }

    suspend fun setCalibratedFullPressure(value: Float?) {
        withContext(Dispatchers.IO) {
        context.stylusDataStore.edit { prefs ->
            if (value == null) prefs.remove(KEY_FULL_PRESSURE) else prefs[KEY_FULL_PRESSURE] = PressureCalibrator.clampFullPressure(value)
        }
        }
    }

    private fun Preferences.action(key: Preferences.Key<String>, fallback: StylusShortcutAction): StylusShortcutAction =
        this[key]?.let { name -> StylusShortcutAction.entries.firstOrNull { it.name == name } } ?: fallback

    suspend fun updateConfig(config: StylusShortcutConfig) {
        withContext(Dispatchers.IO) {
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
            prefs[KEY_SHOW_HOVER_PREVIEW] = config.showHoverPreview
            prefs[KEY_SCRIBBLE_TO_ERASE] = config.scribbleToErase
            prefs[KEY_SQUEEZE_ACTION] = config.squeezeAction.name
            prefs[KEY_DOUBLE_TAP_ACTION] = config.doubleTapAction.name
            prefs[KEY_SLIDE_UP_ACTION] = config.slideUpAction.name
            prefs[KEY_SLIDE_DOWN_ACTION] = config.slideDownAction.name
        }
        }
    }

    companion object {
        private val KEY_PRIMARY_ACTION = stringPreferencesKey("primary_button_action")
        private val KEY_SECONDARY_ACTION = stringPreferencesKey("secondary_button_action")
        private val KEY_CUSTOM_KEY_CODE = intPreferencesKey("custom_key_code")
        private val KEY_CUSTOM_KEY_ACTION = stringPreferencesKey("custom_key_action")
        private val KEY_ERASER_MODE = stringPreferencesKey("eraser_activation_mode")
        private val KEY_SHOW_FLOATING_PILL = booleanPreferencesKey("show_floating_fallback_pill")
        private val KEY_SHOW_HOVER_PREVIEW = booleanPreferencesKey("show_hover_preview")
        private val KEY_SCRIBBLE_TO_ERASE = booleanPreferencesKey("scribble_to_erase")
        private val KEY_FULL_PRESSURE = floatPreferencesKey("calibrated_full_pressure")
        private val KEY_SQUEEZE_ACTION = stringPreferencesKey("focus_pen_squeeze_action")
        private val KEY_DOUBLE_TAP_ACTION = stringPreferencesKey("focus_pen_double_tap_action")
        private val KEY_SLIDE_UP_ACTION = stringPreferencesKey("focus_pen_slide_up_action")
        private val KEY_SLIDE_DOWN_ACTION = stringPreferencesKey("focus_pen_slide_down_action")
    }
}
