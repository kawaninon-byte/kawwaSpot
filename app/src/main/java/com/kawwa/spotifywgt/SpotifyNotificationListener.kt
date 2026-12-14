package com.kawwa.spotifywgt

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import java.io.File
import java.io.FileOutputStream

/**
 * Сервис подключения к официальному Spotify через системный MediaSessionManager.
 * - Не требует API-ключей Spotify, логина или Premium.
 * - Читает обложку, название, исполнителя, длительность и позицию.
 * - Поддерживает нативные кастомные действия Spotify: Сохранить (❤️), Смена режима (Shuffle/Smart) и Повтор.
 * - Плавно обновляет прогресс-бар в виджете, пока играет музыка и включён экран.
 */
class SpotifyNotificationListener : NotificationListenerService() {

    companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"
        const val ACTION_CMD = "com.kawwa.spotifywgt.ACTION_CMD"
        const val EXTRA_CMD = "extra_cmd"
        const val EXTRA_SEEK_PCT = "extra_seek_pct"

        const val CMD_PLAY_PAUSE = "play_pause"
        const val CMD_NEXT = "next"
        const val CMD_PREV = "prev"
        const val CMD_SAVE = "save"
        const val CMD_MODE = "mode"
        const val CMD_REPEAT = "repeat"
        const val CMD_SEEK = "seek"
        const val CMD_SYNC = "sync"

        @Volatile
        var instance: SpotifyNotificationListener? = null
    }

    private var sessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastCoverHash: Int = 0

    private val progressTicker = object : Runnable {
        override fun run() {
            val ctrl = activeController
            val state = ctrl?.playbackState
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val isScreenOn = pm?.isInteractive ?: true

            if (ctrl != null && state != null && state.state == PlaybackState.STATE_PLAYING && isScreenOn) {
                syncFromController(ctrl, saveCover = false)
                mainHandler.postDelayed(this, 3000L)
            }
        }
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            activeController?.let { syncFromController(it, saveCover = true) }
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            activeController?.let { syncFromController(it, saveCover = false) }
            restartTickerIfPlaying()
        }
    }

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        attachBestController(controllers)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        val component = ComponentName(this, SpotifyNotificationListener::class.java)
        try {
            sessionManager?.addOnActiveSessionsChangedListener(sessionsChangedListener, component)
            attachBestController(sessionManager?.getActiveSessions(component))
        } catch (_: SecurityException) {
            // Доступ к уведомлениям ещё не выдан
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(progressTicker)
        activeController?.unregisterCallback(controllerCallback)
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {
        }
        instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CMD) {
            val cmd = intent.getStringExtra(EXTRA_CMD)
            val seekPct = intent.getIntExtra(EXTRA_SEEK_PCT, -1)
            if (cmd != null) handleCommand(cmd, seekPct)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun attachBestController(controllers: List<MediaController>?) {
        val list = controllers.orEmpty()
        // Сначала ищем официальный Spotify, если нет — берём первую активную медиа-сессию
        val chosen = list.firstOrNull { it.packageName == SPOTIFY_PACKAGE }
            ?: list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull()

        if (activeController?.sessionToken != chosen?.sessionToken) {
            activeController?.unregisterCallback(controllerCallback)
            activeController = chosen
            activeController?.registerCallback(controllerCallback)
        }

        if (chosen != null) {
            syncFromController(chosen, saveCover = true)
            restartTickerIfPlaying()
        }
    }

    private fun restartTickerIfPlaying() {
        mainHandler.removeCallbacks(progressTicker)
        if (activeController?.playbackState?.state == PlaybackState.STATE_PLAYING) {
            mainHandler.postDelayed(progressTicker, 3000L)
        }
    }

    fun handleCommand(cmd: String, seekPct: Int = -1) {
        if (activeController == null) {
            try {
                val component = ComponentName(this, SpotifyNotificationListener::class.java)
                attachBestController(sessionManager?.getActiveSessions(component))
            } catch (_: Exception) {
            }
        }

        val ctrl = activeController
        if (ctrl == null) {
            // Если Spotify выгружен — запускаем его при нажатии Play
            if (cmd == CMD_PLAY_PAUSE) {
                val launch = packageManager.getLaunchIntentForPackage(SPOTIFY_PACKAGE)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                }
            }
            return
        }

        val controls = ctrl.transportControls
        val state = ctrl.playbackState
        val actions = state?.customActions.orEmpty()

        when (cmd) {
            CMD_PLAY_PAUSE -> {
                if (state?.state == PlaybackState.STATE_PLAYING) controls.pause()
                else controls.play()
            }
            CMD_NEXT -> controls.skipToNext()
            CMD_PREV -> controls.skipToPrevious()
            CMD_SAVE -> {
                // Spotify отдаёт действие добавления/удаления из «Любимых треков» через CustomAction
                val saveAction = actions.firstOrNull { act ->
                    val id = act.action.uppercase()
                    val name = act.name.toString().uppercase()
                    id.contains("COLLECTION") || id.contains("HEART") || id.contains("LIKE") ||
                        id.contains("THUMBS_UP") || id.contains("SAVE") ||
                        name.contains("LIKE") || name.contains("SAVE") || name.contains("СОХРАН") || name.contains("НРАВИТ")
                }
                if (saveAction != null) {
                    controls.sendCustomAction(saveAction, saveAction.extras)
                    // Оптимистично переключаем локальный индикатор до прихода колбэка
                    val current = WidgetStateStore.loadState(this)
                    WidgetStateStore.saveCustomFlags(this, !current.isSaved, current.modeLabel, current.isModeActive, current.repeatLabel, current.isRepeatActive)
                }
            }
            CMD_MODE -> {
                // Смена режима воспроизведения Spotify (Обычный / Перемешать / Smart Shuffle)
                val shuffleAction = actions.firstOrNull { act ->
                    val id = act.action.uppercase()
                    val name = act.name.toString().uppercase()
                    id.contains("SHUFFLE") || name.contains("SHUFFLE") || name.contains("ПЕРЕМЕШ") || name.contains("SMART")
                }
                if (shuffleAction != null) {
                    controls.sendCustomAction(shuffleAction, shuffleAction.extras)
                } else {
                    ctrl.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                }
            }
            CMD_REPEAT -> {
                // Переключение режима повтора (Выкл / Все / Один трек)
                val repeatAction = actions.firstOrNull { act ->
                    val id = act.action.uppercase()
                    val name = act.name.toString().uppercase()
                    id.contains("REPEAT") || name.contains("REPEAT") || name.contains("ПОВТОР")
                }
                if (repeatAction != null) {
                    controls.sendCustomAction(repeatAction, repeatAction.extras)
                }
            }
            CMD_SEEK -> {
                // Перемотка трека в Spotify по нажатию на нужный участок прогресс-бара
                if (seekPct in 0..100) {
                    val durationMs = ctrl.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    if (durationMs > 0L) {
                        val targetMs = (durationMs * seekPct.toLong()) / 100L
                        controls.seekTo(targetMs)
                        val cur = WidgetStateStore.loadState(this)
                        WidgetStateStore.saveTrackState(
                            context = this,
                            title = cur.title,
                            artist = cur.artist,
                            durationMs = durationMs,
                            positionMs = targetMs,
                            isPlaying = cur.isPlaying,
                            isSaved = cur.isSaved,
                            modeLabel = cur.modeLabel,
                            isModeActive = cur.isModeActive,
                            repeatLabel = cur.repeatLabel,
                            isRepeatActive = cur.isRepeatActive,
                            packageName = cur.packageName
                        )
                        SpotifyWidgetProvider.updateAllWidgets(this)
                    }
                }
            }
            CMD_SYNC -> {
                syncFromController(ctrl, saveCover = true)
            }
        }

        mainHandler.postDelayed({
            activeController?.let { syncFromController(it, saveCover = false) }
        }, 350L)
    }

    private fun syncFromController(ctrl: MediaController, saveCover: Boolean) {
        val meta = ctrl.metadata
        val state = ctrl.playbackState

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: "Включи трек в Spotify"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: "Spotify не играет"
        val durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val basePos = state?.position ?: 0L
        val lastUpdate = state?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime()
        val speed = state?.playbackSpeed ?: 1f
        val currentPosMs = if (isPlaying) {
            (basePos + ((SystemClock.elapsedRealtime() - lastUpdate) * speed).toLong()).coerceIn(0L, maxOf(durationMs, basePos))
        } else {
            basePos.coerceAtLeast(0L)
        }

        // Разбираем текущие статусы кнопок Spotify из CustomActions
        val actions = state?.customActions.orEmpty()
        var isSaved = false
        var modeLabel = "Обычный"
        var isModeActive = false
        var repeatLabel = "Выкл"
        var isRepeatActive = false

        for (act in actions) {
            val id = act.action.uppercase()
            if (id.contains("REMOVE_FROM_COLLECTION") || id.contains("UNLIKE") || id.contains("IN_COLLECTION")) {
                isSaved = true
            }
            if (id.contains("SHUFFLE")) {
                when {
                    id.contains("SMART") -> {
                        modeLabel = "Smart"
                        isModeActive = true
                    }
                    id.contains("OFF") || id.contains("DISABLE") -> {
                        // Если доступное действие — «выключить shuffle», значит сейчас он включён
                        modeLabel = "Перемеш."
                        isModeActive = true
                    }
                }
            }
            if (id.contains("REPEAT")) {
                when {
                    id.contains("REPEAT_ONE") || id.contains("TRACK") -> {
                        repeatLabel = "1 трек"
                        isRepeatActive = true
                    }
                    id.contains("OFF") -> {
                        repeatLabel = "Повтор"
                        isRepeatActive = true
                    }
                }
            }
        }

        if (saveCover) {
            val bmp = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            if (bmp != null) {
                val hash = title.hashCode() * 31 + artist.hashCode()
                if (hash != lastCoverHash || !File(filesDir, WidgetStateStore.COVER_FILE).exists()) {
                    lastCoverHash = hash
                    saveCoverBitmap(bmp)
                }
            }
        }

        WidgetStateStore.saveTrackState(
            context = this,
            title = title,
            artist = artist,
            durationMs = durationMs,
            positionMs = currentPosMs,
            isPlaying = isPlaying,
            isSaved = isSaved,
            modeLabel = modeLabel,
            isModeActive = isModeActive,
            repeatLabel = repeatLabel,
            isRepeatActive = isRepeatActive,
            packageName = ctrl.packageName
        )

        SpotifyWidgetProvider.updateAllWidgets(this)
    }

    private fun saveCoverBitmap(source: Bitmap) {
        try {
            val scaled = Bitmap.createScaledBitmap(source, 256, 256, true)
            val outFile = File(filesDir, WidgetStateStore.COVER_FILE)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.PNG, 92, fos)
            }
        } catch (_: Exception) {
        }
    }
}
