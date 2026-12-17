package com.example.iptvplayer.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.playerSettingsDataStore by preferencesDataStore(name = "iptv_player_settings")

/** Player preferences that carry over from one video to the next. */
class PlayerSettingsStore(private val context: Context) {
    private val zoomToFillKey = booleanPreferencesKey("zoom_to_fill")

    /**
     * true: the video is zoomed in to fill the whole screen (edges may be cut off).
     * false: the whole picture is shown, with black bars where the shapes differ.
     */
    val zoomToFill: Flow<Boolean> = context.playerSettingsDataStore.data.map { prefs ->
        prefs[zoomToFillKey] ?: false
    }

    suspend fun setZoomToFill(enabled: Boolean) {
        context.playerSettingsDataStore.edit { prefs -> prefs[zoomToFillKey] = enabled }
    }
}
