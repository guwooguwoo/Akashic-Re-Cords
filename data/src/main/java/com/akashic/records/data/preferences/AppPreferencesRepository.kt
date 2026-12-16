
package com.akashic.records.data.preferences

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

private val Context.appPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "akashic_app_preferences"
)

data class AppGlobalSettings(
    val autoSaveEnabled: Boolean = true,
    val autoSaveIntervalSeconds: Int = 30,
    val tabSize: Int = 4,
    val useSpaces: Boolean = true,
    val showHiddenFiles: Boolean = false,
    val defaultAiProviderId: String = "gemini",
    val projectListViewMode: String = "LIST"
)

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val AUTO_SAVE_ENABLED = booleanPreferencesKey("auto_save_enabled")
        val AUTO_SAVE_INTERVAL_SEC = intPreferencesKey("auto_save_interval_sec")
        val TAB_SIZE = intPreferencesKey("tab_size")
        val USE_SPACES = booleanPreferencesKey("use_spaces")
        val SHOW_HIDDEN_FILES = booleanPreferencesKey("show_hidden_files")
        val DEFAULT_AI_PROVIDER_ID = stringPreferencesKey("default_ai_provider_id")
        val PROJECT_LIST_VIEW_MODE = stringPreferencesKey("project_list_view_mode")
    }

    val settingsFlow: Flow<AppGlobalSettings> =
        context.appPreferencesDataStore.data.map { prefs ->
            AppGlobalSettings(
                autoSaveEnabled = prefs[Keys.AUTO_SAVE_ENABLED] ?: true,
                autoSaveIntervalSeconds = prefs[Keys.AUTO_SAVE_INTERVAL_SEC] ?: 30,
                tabSize = prefs[Keys.TAB_SIZE] ?: 4,
                useSpaces = prefs[Keys.USE_SPACES] ?: true,
                showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: false,
                defaultAiProviderId = prefs[Keys.DEFAULT_AI_PROVIDER_ID] ?: "gemini",
                projectListViewMode = prefs[Keys.PROJECT_LIST_VIEW_MODE]
                    ?.takeIf { it == "LIST" || it == "GRID" }
                    ?: "LIST"
            )
        }

    suspend fun updateSettings(
        transform: (AppGlobalSettings) -> AppGlobalSettings
    ) {
        context.appPreferencesDataStore.edit { prefs ->
            val current = AppGlobalSettings(
                autoSaveEnabled = prefs[Keys.AUTO_SAVE_ENABLED] ?: true,
                autoSaveIntervalSeconds = prefs[Keys.AUTO_SAVE_INTERVAL_SEC] ?: 30,
                tabSize = prefs[Keys.TAB_SIZE] ?: 4,
                useSpaces = prefs[Keys.USE_SPACES] ?: true,
                showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: false,
                defaultAiProviderId = prefs[Keys.DEFAULT_AI_PROVIDER_ID] ?: "gemini",
                projectListViewMode = prefs[Keys.PROJECT_LIST_VIEW_MODE]
                    ?.takeIf { it == "LIST" || it == "GRID" }
                    ?: "LIST"
            )

            val updated = transform(current)

            prefs[Keys.AUTO_SAVE_ENABLED] = updated.autoSaveEnabled
            prefs[Keys.AUTO_SAVE_INTERVAL_SEC] =
                updated.autoSaveIntervalSeconds.coerceIn(1, 30)
            prefs[Keys.TAB_SIZE] = updated.tabSize.coerceIn(1, 16)
            prefs[Keys.USE_SPACES] = updated.useSpaces
            prefs[Keys.SHOW_HIDDEN_FILES] = updated.showHiddenFiles
            prefs[Keys.DEFAULT_AI_PROVIDER_ID] = updated.defaultAiProviderId
            prefs[Keys.PROJECT_LIST_VIEW_MODE] =
                if (updated.projectListViewMode == "GRID") "GRID" else "LIST"
        }
    }
}
