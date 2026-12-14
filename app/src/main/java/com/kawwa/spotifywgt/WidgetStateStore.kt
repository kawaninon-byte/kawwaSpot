package com.kawwa.spotifywgt

import android.content.Context

data class TrackWidgetState(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean,
    val isSaved: Boolean,
    val modeLabel: String,
    val isModeActive: Boolean,
    val repeatLabel: String,
    val isRepeatActive: Boolean,
    val packageName: String
)

object WidgetStateStore {
    private const val PREFS = "kawwa_spot_prefs"
    const val COVER_FILE = "current_cover.png"

    private const val KEY_GLASS = "glass_enabled"

    fun isGlassEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_GLASS, true)

    fun setGlassEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_GLASS, enabled).apply()
    }

    fun saveTrackState(
        context: Context,
        title: String,
        artist: String,
        durationMs: Long,
        positionMs: Long,
        isPlaying: Boolean,
        isSaved: Boolean,
        modeLabel: String,
        isModeActive: Boolean,
        repeatLabel: String,
        isRepeatActive: Boolean,
        packageName: String
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putLong("durationMs", durationMs)
            .putLong("positionMs", positionMs)
            .putBoolean("isPlaying", isPlaying)
            .putBoolean("isSaved", isSaved)
            .putString("modeLabel", modeLabel)
            .putBoolean("isModeActive", isModeActive)
            .putString("repeatLabel", repeatLabel)
            .putBoolean("isRepeatActive", isRepeatActive)
            .putString("packageName", packageName)
            .apply()
    }

    fun saveCustomFlags(
        context: Context,
        isSaved: Boolean,
        modeLabel: String,
        isModeActive: Boolean,
        repeatLabel: String,
        isRepeatActive: Boolean
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("isSaved", isSaved)
            .putString("modeLabel", modeLabel)
            .putBoolean("isModeActive", isModeActive)
            .putString("repeatLabel", repeatLabel)
            .putBoolean("isRepeatActive", isRepeatActive)
            .apply()
        SpotifyWidgetProvider.updateAllWidgets(context)
    }

    fun loadState(context: Context): TrackWidgetState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return TrackWidgetState(
            title = p.getString("title", "Открой Spotify") ?: "Открой Spotify",
            artist = p.getString("artist", "Нажми ▶ чтобы начать") ?: "Нажми ▶ чтобы начать",
            durationMs = p.getLong("durationMs", 0L),
            positionMs = p.getLong("positionMs", 0L),
            isPlaying = p.getBoolean("isPlaying", false),
            isSaved = p.getBoolean("isSaved", false),
            modeLabel = p.getString("modeLabel", "Обычный") ?: "Обычный",
            isModeActive = p.getBoolean("isModeActive", false),
            repeatLabel = p.getString("repeatLabel", "Выкл") ?: "Выкл",
            isRepeatActive = p.getBoolean("isRepeatActive", false),
            packageName = p.getString("packageName", SpotifyNotificationListener.SPOTIFY_PACKAGE)
                ?: SpotifyNotificationListener.SPOTIFY_PACKAGE
        )
    }
}
