package com.kawwa.spotifywgt

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat

/**
 * Экран настройки kawwaSpot с плавными нативными анимациями:
 * - Каскадное появление карточек с DecelerateInterpolator.
 * - Пружинный отклик кнопок (OvershootInterpolator) при нажатии.
 * - Мягкое пульсирующее свечение логотипа.
 * - Мгновенное переключение Liquid Glass с плавным переходом.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvAccessStatus: TextView
    private lateinit var btnGrantAccess: Button
    private lateinit var switchGlass: Switch
    private var logoPulse: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvAccessStatus = findViewById(R.id.tv_access_status)
        btnGrantAccess = findViewById(R.id.btn_grant_access)
        switchGlass = findViewById(R.id.switch_glass)
        val btnPin = findViewById<Button>(R.id.btn_pin_widget)
        val logoView = findViewById<View>(R.id.iv_app_logo)
        val cardHeader = findViewById<View>(R.id.card_header)
        val cardAccess = findViewById<View>(R.id.card_access)
        val cardGlass = findViewById<View>(R.id.card_glass)

        // Каскадная анимация появления интерфейса при открытии приложения
        animateEntrance(listOf(cardHeader, cardAccess, cardGlass, btnPin))

        // Мягкое «дыхание» логотипа kawwaSpot
        logoPulse = ObjectAnimator.ofFloat(logoView, View.SCALE_X, 1f, 1.06f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        ObjectAnimator.ofFloat(logoView, View.SCALE_Y, 1f, 1.06f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        switchGlass.isChecked = WidgetStateStore.isGlassEnabled(this)
        updateGlassCardStyle(cardGlass, switchGlass.isChecked)

        switchGlass.setOnCheckedChangeListener { _, isChecked ->
            WidgetStateStore.setGlassEnabled(this, isChecked)
            SpotifyWidgetProvider.updateAllWidgets(this)
            animateSpringPop(cardGlass, 0.97f)
            updateGlassCardStyle(cardGlass, isChecked)
            Toast.makeText(
                this,
                if (isChecked) "Liquid Glass включён" else "Liquid Glass отключён",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnGrantAccess.setOnClickListener { v ->
            animateSpringPop(v, 0.93f)
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnPin.setOnClickListener { v ->
            animateSpringPop(v, 0.93f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = getSystemService(AppWidgetManager::class.java)
                val provider = ComponentName(this, SpotifyWidgetProvider::class.java)
                if (manager != null && manager.isRequestPinAppWidgetSupported) {
                    manager.requestPinAppWidget(provider, null, null)
                } else {
                    Toast.makeText(this, "Добавьте kawwaSpot через меню виджетов рабочего стола", Toast.LENGTH_LONG).show()
                }
            } else {
                Toast.makeText(this, "Удерживайте пустое место на экране → Виджеты → kawwaSpot", Toast.LENGTH_LONG).show()
            }
            SpotifyWidgetProvider.updateAllWidgets(this)
        }
    }

    private fun updateGlassCardStyle(card: View, isGlass: Boolean) {
        card.setBackgroundResource(if (isGlass) R.drawable.bg_widget_glass else R.drawable.bg_widget_solid)
    }

    private fun animateEntrance(views: List<View>) {
        val density = resources.displayMetrics.density
        views.forEachIndexed { idx, view ->
            view.alpha = 0f
            view.translationY = 26f * density
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(idx * 75L)
                .setDuration(420L)
                .setInterpolator(DecelerateInterpolator(2f))
                .start()
        }
    }

    private fun animateSpringPop(view: View, downScale: Float) {
        view.animate()
            .scaleX(downScale).scaleY(downScale)
            .setDuration(90L)
            .withEndAction {
                view.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(260L)
                    .setInterpolator(OvershootInterpolator(2.2f))
                    .start()
            }.start()
    }

    override fun onDestroy() {
        logoPulse?.cancel()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(this)
        val granted = enabledPackages.contains(packageName)
        if (granted) {
            tvAccessStatus.text = "✓ Доступ к Spotify подключён"
            tvAccessStatus.setTextColor(0xFF1ED760.toInt())
            btnGrantAccess.text = "Открыть настройки доступа"
            SpotifyNotificationListener.instance?.handleCommand(SpotifyNotificationListener.CMD_SYNC)
        } else {
            tvAccessStatus.text = "⚠ Нужно выдать доступ к уведомлениям для kawwaSpot"
            tvAccessStatus.setTextColor(0xFFFBBF24.toInt())
            btnGrantAccess.text = "Выдать доступ к Spotify"
        }
    }
}
