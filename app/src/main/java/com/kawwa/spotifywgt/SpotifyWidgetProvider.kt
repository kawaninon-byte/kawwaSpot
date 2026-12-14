package com.kawwa.spotifywgt

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.io.File

/**
 * Нативный виджет 4×2 для официального Spotify (kawwaSpot).
 * - Переключение стиля Liquid Glass (Вкл/Выкл).
 * - Обложка со скруглением + открытие Spotify по тапу.
 * - Живой таймер (Chronometer) + прогресс-бар.
 * - Кнопки: Смена режима, Назад, Пауза/Плей, Вперёд, Повтор, Сохранить ❤️.
 */
class SpotifyWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_CONTROL = "com.kawwa.spotifywgt.ACTION_CONTROL"
        const val EXTRA_CMD = "extra_cmd"
        const val EXTRA_SEEK_PCT = "extra_seek_pct"

        private val SEEK_ZONE_IDS = intArrayOf(
            R.id.seek_0, R.id.seek_1, R.id.seek_2, R.id.seek_3, R.id.seek_4,
            R.id.seek_5, R.id.seek_6, R.id.seek_7, R.id.seek_8, R.id.seek_9
        )
        private val SEEK_PERCENTS = intArrayOf(0, 11, 22, 33, 44, 55, 66, 77, 88, 95)

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SpotifyWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_spotify_4x2)
            val st = WidgetStateStore.loadState(context)
            val isGlass = WidgetStateStore.isGlassEnabled(context)

            // 1. Включение / отключение эффекта Liquid Glass
            views.setInt(
                R.id.widget_root,
                "setBackgroundResource",
                if (isGlass) R.drawable.bg_widget_glass else R.drawable.bg_widget_solid
            )
            val btnBg = if (isGlass) R.drawable.bg_btn_glass else R.drawable.bg_btn_solid
            views.setInt(R.id.btn_save, "setBackgroundResource", btnBg)
            views.setInt(R.id.btn_mode, "setBackgroundResource", btnBg)
            views.setInt(R.id.btn_prev, "setBackgroundResource", btnBg)
            views.setInt(R.id.btn_next, "setBackgroundResource", btnBg)
            views.setInt(R.id.btn_repeat, "setBackgroundResource", btnBg)

            // 2. Обложка трека + клик для открытия Spotify
            val coverFile = File(context.filesDir, WidgetStateStore.COVER_FILE)
            if (coverFile.exists()) {
                val bmp = BitmapFactory.decodeFile(coverFile.absolutePath)
                if (bmp != null) {
                    views.setImageViewBitmap(R.id.iv_cover, makeRoundedBitmap(bmp, 36f))
                } else {
                    views.setImageViewResource(R.id.iv_cover, R.drawable.ic_kawwa_spot)
                }
            } else {
                views.setImageViewResource(R.id.iv_cover, R.drawable.ic_kawwa_spot)
            }

            val openSpotifyIntent = context.packageManager.getLaunchIntentForPackage(st.packageName)
                ?: context.packageManager.getLaunchIntentForPackage(SpotifyNotificationListener.SPOTIFY_PACKAGE)
                ?: Intent(context, MainActivity::class.java)
            openSpotifyIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val openPi = PendingIntent.getActivity(
                context, 10, openSpotifyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.iv_cover, openPi)

            // Клик по тексту открывает настройки kawwaSpot (где можно вкл/выкл стекло)
            val settingsPi = PendingIntent.getActivity(
                context, 11,
                Intent(context, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.track_info_box, settingsPi)

            // 3. Текст трека и режим
            views.setTextViewText(R.id.tv_title, st.title)
            views.setTextViewText(R.id.tv_artist, st.artist)
            views.setTextViewText(R.id.tv_mode_badge, "Spotify • ${st.modeLabel}")

            // 4. Живой таймер (Chronometer) + прогресс-бар
            views.setTextViewText(R.id.tv_duration, formatMs(st.durationMs))
            val progressPct = if (st.durationMs > 0L) {
                ((st.positionMs * 100L) / st.durationMs).toInt().coerceIn(0, 100)
            } else 0
            views.setProgressBar(R.id.pb_track, 100, progressPct, false)

            if (st.isPlaying && st.durationMs > 0L) {
                views.setViewVisibility(R.id.tv_elapsed_static, View.GONE)
                views.setViewVisibility(R.id.chrono_elapsed, View.VISIBLE)
                views.setChronometer(R.id.chrono_elapsed, SystemClock.elapsedRealtime() - st.positionMs, "%s", true)
            } else {
                views.setViewVisibility(R.id.chrono_elapsed, View.GONE)
                views.setViewVisibility(R.id.tv_elapsed_static, View.VISIBLE)
                views.setTextViewText(R.id.tv_elapsed_static, formatMs(st.positionMs))
            }

            // 5. Векторные иконки управления (Play/Pause, Save, Shuffle/Smart, Repeat)
            views.setImageViewResource(R.id.btn_play, if (st.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            views.setImageViewResource(R.id.btn_save, if (st.isSaved) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline)

            val modeRes = when {
                st.modeLabel == "Smart" -> R.drawable.ic_smart_shuffle
                st.isModeActive -> R.drawable.ic_shuffle_active
                else -> R.drawable.ic_shuffle
            }
            views.setImageViewResource(R.id.btn_mode, modeRes)

            val repRes = when {
                st.repeatLabel == "1 трек" -> R.drawable.ic_repeat_one
                st.isRepeatActive -> R.drawable.ic_repeat_active
                else -> R.drawable.ic_repeat
            }
            views.setImageViewResource(R.id.btn_repeat, repRes)

            // Привязка PendingIntent ко всем кнопкам управления
            views.setOnClickPendingIntent(R.id.btn_play, makeCmdPi(context, 101, SpotifyNotificationListener.CMD_PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.btn_prev, makeCmdPi(context, 102, SpotifyNotificationListener.CMD_PREV))
            views.setOnClickPendingIntent(R.id.btn_next, makeCmdPi(context, 103, SpotifyNotificationListener.CMD_NEXT))
            views.setOnClickPendingIntent(R.id.btn_save, makeCmdPi(context, 104, SpotifyNotificationListener.CMD_SAVE))
            views.setOnClickPendingIntent(R.id.btn_mode, makeCmdPi(context, 105, SpotifyNotificationListener.CMD_MODE))
            views.setOnClickPendingIntent(R.id.btn_repeat, makeCmdPi(context, 106, SpotifyNotificationListener.CMD_REPEAT))

            // 6. Интерактивная перемотка по нажатию на любую часть прогресс-бара (10 зон 0%..95%)
            for (i in SEEK_ZONE_IDS.indices) {
                views.setOnClickPendingIntent(SEEK_ZONE_IDS[i], makeSeekPi(context, 200 + i, SEEK_PERCENTS[i]))
            }

            manager.updateAppWidget(appWidgetId, views)
        }

        private fun makeCmdPi(context: Context, reqCode: Int, cmd: String): PendingIntent {
            val intent = Intent(context, SpotifyWidgetProvider::class.java).apply {
                action = ACTION_CONTROL
                putExtra(EXTRA_CMD, cmd)
            }
            return PendingIntent.getBroadcast(
                context, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun makeSeekPi(context: Context, reqCode: Int, pct: Int): PendingIntent {
            val intent = Intent(context, SpotifyWidgetProvider::class.java).apply {
                action = ACTION_CONTROL
                putExtra(EXTRA_CMD, SpotifyNotificationListener.CMD_SEEK)
                putExtra(EXTRA_SEEK_PCT, pct)
            }
            return PendingIntent.getBroadcast(
                context, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun formatMs(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val m = totalSec / 60L
            val s = totalSec % 60L
            return String.format("%02d:%02d", m, s)
        }

        private fun makeRoundedBitmap(src: Bitmap, radius: Float): Bitmap {
            val output = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = Rect(0, 0, src.width, src.height)
            val rectF = RectF(rect)
            canvas.drawARGB(0, 0, 0, 0)
            canvas.drawRoundRect(rectF, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(src, rect, rect, paint)
            return output
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        SpotifyNotificationListener.instance?.handleCommand(SpotifyNotificationListener.CMD_SYNC)
        for (id in appWidgetIds) updateWidget(context, appWidgetManager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_CONTROL) {
            val cmd = intent.getStringExtra(EXTRA_CMD) ?: return
            val seekPct = intent.getIntExtra(EXTRA_SEEK_PCT, -1)
            val svc = SpotifyNotificationListener.instance
            if (svc != null) {
                svc.handleCommand(cmd, seekPct)
            } else {
                // Если сервис спал — пробуем разбудить через startService
                try {
                    val wake = Intent(context, SpotifyNotificationListener::class.java).apply {
                        action = SpotifyNotificationListener.ACTION_CMD
                        putExtra(SpotifyNotificationListener.EXTRA_CMD, cmd)
                        putExtra(SpotifyNotificationListener.EXTRA_SEEK_PCT, seekPct)
                    }
                    context.startService(wake)
                } catch (_: Exception) {
                }
            }
        }
    }
}
