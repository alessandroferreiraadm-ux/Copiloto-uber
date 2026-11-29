package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "copiloto_workbench_prefs")

enum class ThemePreference(val label: String) {
    DARK("Escuro Cockpit"),
    LIGHT("Claro"),
    SYSTEM("Sistema")
}

data class WorkbenchSettings(
    val targetPackage: String = "com.ubercab.driver",
    val includeNotImportantViews: Boolean = true,
    val inspectAllWindows: Boolean = true,
    val preserveLastValidOffer: Boolean = true,
    val throttleUiMs: Int = 140,
    val themePreference: ThemePreference = ThemePreference.DARK
)

class UserSettingsRepository(context: Context) {
    private val dataStore = context.applicationContext.dataStore

    private object Keys {
        val TARGET_PACKAGE = stringPreferencesKey("target_package")
        val INCLUDE_NOT_IMPORTANT_VIEWS = booleanPreferencesKey("include_not_important_views")
        val INSPECT_ALL_WINDOWS = booleanPreferencesKey("inspect_all_windows")
        val PRESERVE_LAST_VALID_OFFER = booleanPreferencesKey("preserve_last_valid_offer")
        val THROTTLE_UI_MS = intPreferencesKey("throttle_ui_ms")
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
    }

    val settingsFlow: Flow<WorkbenchSettings> = dataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_PREFERENCE]?.let { name ->
            ThemePreference.entries.firstOrNull { it.name == name }
        } ?: ThemePreference.DARK

        WorkbenchSettings(
            targetPackage = prefs[Keys.TARGET_PACKAGE] ?: "com.ubercab.driver",
            includeNotImportantViews = prefs[Keys.INCLUDE_NOT_IMPORTANT_VIEWS] ?: true,
            inspectAllWindows = prefs[Keys.INSPECT_ALL_WINDOWS] ?: true,
            preserveLastValidOffer = prefs[Keys.PRESERVE_LAST_VALID_OFFER] ?: true,
            throttleUiMs = prefs[Keys.THROTTLE_UI_MS] ?: 140,
            themePreference = theme
        )
    }

    suspend fun setIncludeNotImportantViews(enabled: Boolean) {
        dataStore.edit { it[Keys.INCLUDE_NOT_IMPORTANT_VIEWS] = enabled }
    }

    suspend fun setInspectAllWindows(enabled: Boolean) {
        dataStore.edit { it[Keys.INSPECT_ALL_WINDOWS] = enabled }
    }

    suspend fun setPreserveLastValidOffer(enabled: Boolean) {
        dataStore.edit { it[Keys.PRESERVE_LAST_VALID_OFFER] = enabled }
    }

    suspend fun setThrottleUiMs(ms: Int) {
        dataStore.edit { it[Keys.THROTTLE_UI_MS] = ms.coerceIn(0, 1000) }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        dataStore.edit { it[Keys.THEME_PREFERENCE] = theme.name }
    }
}
