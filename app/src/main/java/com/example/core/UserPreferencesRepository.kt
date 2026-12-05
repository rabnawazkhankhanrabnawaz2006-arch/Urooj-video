package com.example.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "studio_prefs")

data class StudioPreferences(
    val darkThemeEnabled: Boolean = true,
    val uiLanguage: String = "en",
    val customRenderEndpoint: String = "",
    val githubVersionJsonUrl: String = "",
    val dismissedUpdateVersionCode: Long = 0L,
    val lastNotifiedVersionCode: Long = 0L,
    val lastUpdateCheckMs: Long = 0L
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme_enabled")
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val CUSTOM_RENDER_ENDPOINT = stringPreferencesKey("custom_render_endpoint")
        val GITHUB_VERSION_JSON_URL = stringPreferencesKey("github_version_json_url")
        val DISMISSED_UPDATE_VERSION_CODE = longPreferencesKey("dismissed_update_version_code")
        val LAST_NOTIFIED_VERSION_CODE = longPreferencesKey("last_notified_version_code")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    }

    val preferences: Flow<StudioPreferences> = context.studioDataStore.data.map { prefs ->
        StudioPreferences(
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            uiLanguage = prefs[Keys.UI_LANGUAGE] ?: "en",
            customRenderEndpoint = prefs[Keys.CUSTOM_RENDER_ENDPOINT] ?: "",
            githubVersionJsonUrl = prefs[Keys.GITHUB_VERSION_JSON_URL] ?: "",
            dismissedUpdateVersionCode = prefs[Keys.DISMISSED_UPDATE_VERSION_CODE] ?: 0L,
            lastNotifiedVersionCode = prefs[Keys.LAST_NOTIFIED_VERSION_CODE] ?: 0L,
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setUiLanguage(languageCode: String) {
        context.studioDataStore.edit { it[Keys.UI_LANGUAGE] = languageCode }
    }

    suspend fun setCustomRenderEndpoint(url: String) {
        context.studioDataStore.edit { it[Keys.CUSTOM_RENDER_ENDPOINT] = url.trim() }
    }

    suspend fun setGithubVersionJsonUrl(url: String) {
        context.studioDataStore.edit { it[Keys.GITHUB_VERSION_JSON_URL] = url.trim() }
    }

    suspend fun setDismissedUpdateVersionCode(versionCode: Long) {
        context.studioDataStore.edit { it[Keys.DISMISSED_UPDATE_VERSION_CODE] = versionCode }
    }

    suspend fun setLastNotifiedVersionCode(versionCode: Long) {
        context.studioDataStore.edit { it[Keys.LAST_NOTIFIED_VERSION_CODE] = versionCode }
    }

    suspend fun setLastUpdateCheckMs(timestampMs: Long) {
        context.studioDataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = timestampMs }
    }
}
