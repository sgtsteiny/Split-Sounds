package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.splitSoundsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "split_sounds_prefs",
)

data class UserPreferences(
    val githubRepoSlug: String = DEFAULT_GITHUB_REPO,
    val autoCheckUpdates: Boolean = true,
    val showInactiveInTile: Boolean = false,
    val sliderHapticsEnabled: Boolean = true,
    val setupBannerDismissed: Boolean = false,
) {
    companion object {
        const val DEFAULT_GITHUB_REPO = "sgtsteiny/Split-Sounds"
    }
}

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val SHOW_INACTIVE_IN_TILE = booleanPreferencesKey("show_inactive_in_tile")
        val SLIDER_HAPTICS_ENABLED = booleanPreferencesKey("slider_haptics_enabled")
        val SETUP_BANNER_DISMISSED = booleanPreferencesKey("setup_banner_dismissed")
    }

    val preferences: Flow<UserPreferences> = context.splitSoundsDataStore.data.map { prefs ->
        UserPreferences(
            githubRepoSlug = prefs[Keys.GITHUB_REPO_SLUG]
                ?.takeIf { it.isNotBlank() }
                ?: UserPreferences.DEFAULT_GITHUB_REPO,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            showInactiveInTile = prefs[Keys.SHOW_INACTIVE_IN_TILE] ?: false,
            sliderHapticsEnabled = prefs[Keys.SLIDER_HAPTICS_ENABLED] ?: true,
            setupBannerDismissed = prefs[Keys.SETUP_BANNER_DISMISSED] ?: false,
        )
    }

    suspend fun setGithubRepoSlug(slug: String) {
        val cleaned = normalizeRepoSlug(slug)
        context.splitSoundsDataStore.edit { prefs ->
            prefs[Keys.GITHUB_REPO_SLUG] = cleaned.ifBlank { UserPreferences.DEFAULT_GITHUB_REPO }
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.splitSoundsDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setShowInactiveInTile(show: Boolean) {
        context.splitSoundsDataStore.edit { it[Keys.SHOW_INACTIVE_IN_TILE] = show }
    }

    suspend fun setSliderHapticsEnabled(enabled: Boolean) {
        context.splitSoundsDataStore.edit { it[Keys.SLIDER_HAPTICS_ENABLED] = enabled }
    }

    suspend fun setSetupBannerDismissed(dismissed: Boolean) {
        context.splitSoundsDataStore.edit { it[Keys.SETUP_BANNER_DISMISSED] = dismissed }
    }

    companion object {
        fun normalizeRepoSlug(raw: String): String {
            return raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .trim('/')
                .removeSuffix(".git")
        }
    }
}
