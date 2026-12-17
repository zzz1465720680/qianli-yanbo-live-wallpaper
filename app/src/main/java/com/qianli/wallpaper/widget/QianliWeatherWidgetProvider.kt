package com.qianli.wallpaper.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.util.Log
import android.widget.RemoteViews
import com.qianli.wallpaper.R
import com.qianli.wallpaper.data.EnvRepository
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * 4x2 Frameless Song-Colophon Time & Weather AppWidgetProvider for 《千里烟波》.
 * Designed for crisp high-DPI rendering and reliable minute updates on HyperOS 3.0 (Android 16).
 */
class QianliWeatherWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        EnvRepository.refreshIfStale(context)
        updateAll(context)
        scheduleNextMinuteTick(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cancelMinuteTick(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        EnvRepository.refreshIfStale(context)
        renderWidgets(context, appWidgetManager, appWidgetIds)
        scheduleNextMinuteTick(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        renderWidgets(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_TICK,
            EnvRepository.ACTION_ENV_UPDATED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_USER_PRESENT -> {
                if (intent.action == Intent.ACTION_USER_PRESENT || intent.action == ACTION_WIDGET_TICK) {
                    EnvRepository.refreshIfStale(context)
                }
                updateAll(context)
            }
        }
    }

    companion object {
        private const val TAG = "QianliWidget"
        const val ACTION_WIDGET_TICK = "com.qianli.wallpaper.ACTION_WIDGET_TICK"
        const val EXTRA_REFRESH_WEATHER = "extra_refresh_weather"

        private const val REQ_MINUTE_TICK = 4101
        private const val REQ_TAP_CLOCK = 4102
        private const val REQ_TAP_WEATHER = 4103

        /**
         * Public static entry point called by EnvRepository and QianliWallpaperService
         * to immediately refresh all pinned 4x2 widgets whenever environment or time changes.
         */
        @JvmStatic
        fun updateAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val component = ComponentName(appCtx, QianliWeatherWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids == null || ids.isEmpty()) {
                cancelMinuteTick(appCtx)
                return
            }
            renderWidgets(appCtx, manager, ids)
            scheduleNextMinuteTick(appCtx)
        }

        private fun renderWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            if (appWidgetIds.isEmpty()) return
            val state = runCatching { EnvRepository.load(context) }
                .getOrElse { com.qianli.wallpaper.data.EnvState() }
            val cal = Calendar.getInstance()
            val density = context.resources.displayMetrics.density.coerceAtLeast(2.0f)
            val clockPi = runCatching { buildClockPendingIntent(context) }.getOrNull()
            val studioPi = runCatching { buildWeatherStudioPendingIntent(context) }.getOrNull()
            val a11ySummary = runCatching {
                QianliWidgetRenderer.buildAccessibilitySummary(state, cal)
            }.getOrDefault("千里烟波时间天气小组件")

            for (widgetId in appWidgetIds) {
                try {
                    val options = runCatching { appWidgetManager.getAppWidgetOptions(widgetId) }.getOrNull()
                    val (wPx, hPx) = resolveBitmapSize(options, density)
                    val bitmap = QianliWidgetRenderer.render(
                        state = state,
                        calendar = cal,
                        targetWidthPx = wPx,
                        targetHeightPx = hPx,
                        nightMooring = EnvRepository.loadSettings(context).nightMooring
                    )
                    val views = RemoteViews(context.packageName, R.layout.widget_qianli).apply {
                        setImageViewBitmap(R.id.widget_canvas_image, bitmap)
                        setContentDescription(R.id.widget_canvas_image, a11ySummary)
                        clockPi?.let { setOnClickPendingIntent(R.id.touch_zone_clock, it) }
                        studioPi?.let { setOnClickPendingIntent(R.id.touch_zone_weather, it) }
                    }
                    appWidgetManager.updateAppWidget(widgetId, views)
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to render widget $widgetId: ${t.message}", t)
                }
            }
        }

        private fun resolveBitmapSize(options: Bundle?, density: Float): Pair<Int, Int> {
            val minWdp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val maxHdp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
            if (minWdp <= 0 || maxHdp <= 0) {
                return 720 to 320
            }
            val rawW = (minWdp * density).roundToInt()
            val rawH = (maxHdp * density).roundToInt()
            val aspect = (rawW.toFloat() / rawH.coerceAtLeast(1)).coerceIn(1.85f, 2.75f)
            // Keep strictly < 1.0 MB ARGB_8888 (max 720 * 340 * 4 = 979 KB) for rock-solid HyperOS Binder IPC
            val targetW = 720
            val targetH = (targetW / aspect).roundToInt().coerceIn(260, 340)
            return targetW to targetH
        }

        private fun buildClockPendingIntent(context: Context): PendingIntent {
            val pm = context.packageManager
            val intent = pm.getLaunchIntentForPackage("com.android.deskclock")
                ?: Intent(AlarmClock.ACTION_SHOW_ALARMS).takeIf { it.resolveActivity(pm) != null }
                ?: buildMainActivityIntent(context, refreshWeather = false)

            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                REQ_TAP_CLOCK,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun buildWeatherStudioPendingIntent(context: Context): PendingIntent {
            val intent = buildMainActivityIntent(context, refreshWeather = true)
            return PendingIntent.getActivity(
                context,
                REQ_TAP_WEATHER,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun buildMainActivityIntent(context: Context, refreshWeather: Boolean): Intent {
            return Intent().apply {
                component = ComponentName(context.packageName, "com.qianli.wallpaper.ui.MainActivity")
                putExtra(EXTRA_REFRESH_WEATHER, refreshWeather)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        private fun scheduleNextMinuteTick(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = buildTickPendingIntent(context)
            val now = System.currentTimeMillis()
            val nextMinute = ((now / 60_000L) + 1L) * 60_000L + 180L
            try {
                if (am.canScheduleExactAlarms()) {
                    am.setExact(AlarmManager.RTC, nextMinute, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC, nextMinute, pi)
                }
            } catch (t: Throwable) {
                runCatching { am.set(AlarmManager.RTC, nextMinute, pi) }
            }
        }

        private fun cancelMinuteTick(context: Context) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.cancel(buildTickPendingIntent(context))
            }
        }

        private fun buildTickPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, QianliWeatherWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_TICK
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_MINUTE_TICK,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
