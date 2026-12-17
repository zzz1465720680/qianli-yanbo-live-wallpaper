package com.qianli.wallpaper.night

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.PowerManager
import android.util.Log
import com.qianli.wallpaper.R
import com.qianli.wallpaper.data.EnvRepository
import com.qianli.wallpaper.widget.QianliWeatherWidgetProvider
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class MooringAdmin : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = NightScheduler.sync(context)
    override fun onDisabled(context: Context, intent: Intent) {
        NightScheduler.cancelTest(context)
        NightScheduler.sync(context)
    }
}

class NightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == NightScheduler.TICK) {
            NightScheduler.receive(context, intent)
        } else {
            // Clock changes, reboot, package update or restored exact-alarm access.
            NightScheduler.cancelTest(context)
            NightScheduler.sync(context)
        }
    }
}

object NightScheduler {
    const val TICK = "com.qianli.wallpaper.NIGHT_TICK"
    private const val TAG = "QianliNight"
    private const val CHANNEL = "mooring_gentle"
    private const val NOTICE = 7011
    private const val TEST = 1500
    private const val RETRY = 1501
    private const val TEST_MS = 20_000L
    private fun prefs(c: Context) = c.getSharedPreferences("night_runtime", Context.MODE_PRIVATE)
    fun admin(c: Context) = ComponentName(c, MooringAdmin::class.java)
    fun hasAdmin(c: Context) = c.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(admin(c)) == true
    fun exact(c: Context) = c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun notifications(c: Context): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    fun last(c: Context): String = prefs(c).getString("last", "").orEmpty()
    fun testing(c: Context) = prefs(c).getLong("test", 0) > System.currentTimeMillis()

    private fun token(c: Context, event: Int, due: Long): PendingIntent {
        val intent = Intent(c, NightReceiver::class.java).setAction(TICK)
            .putExtra("event", event).putExtra("due", due)
        return PendingIntent.getBroadcast(c, 7100 + event, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun cancel(c: Context, event: Int) {
        val pi = token(c, event, 0)
        c.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }

    private fun schedule(c: Context, event: Int, due: Long): Boolean {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = token(c, event, due)
        val lock = event == NightPlan.LOCK || event == RETRY || event == TEST
        // Reserve the idle-allowed quota for the lock. No wakeups for reminders.
        if (am.canScheduleExactAlarms()) {
            try {
                if (lock) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi)
                else am.setExact(AlarmManager.RTC, due, pi)
                return true
            } catch (_: SecurityException) {
                Log.w(TAG, "Exact alarm access changed during scheduling")
            }
        }
        if (event == TEST) return false
        if (lock) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi)
        else am.set(AlarmManager.RTC, due, pi)
        return false
    }

    private fun armDaily(c: Context, event: Int, now: ZonedDateTime) {
        val due = NightPlan.next(now, event).toInstant().toEpochMilli()
        schedule(c, event, due)
    }

    fun sync(c: Context) {
        val enabled = EnvRepository.loadSettings(c).nightMooring
        val now = ZonedDateTime.now()
        for (event in NightPlan.daily) {
            if (enabled) armDaily(c, event, now) else cancel(c, event)
        }
        if (!enabled) {
            cancel(c, RETRY)
            cancelTest(c)
            dismiss(c)
        }
    }

    private fun dismiss(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(NOTICE)

    fun cancelTest(c: Context) {
        cancel(c, TEST)
        prefs(c).edit().remove("test").apply()
        dismiss(c)
    }

    fun startTest(c: Context): Boolean {
        if (!hasAdmin(c) || !exact(c) || !EnvRepository.loadSettings(c).nightMooring) return false
        val due = System.currentTimeMillis() + TEST_MS
        if (!schedule(c, TEST, due)) return false
        prefs(c).edit().putLong("test", due).apply()
        notify(c, "夜泊试锁", "20 秒后锁屏一次，日常时段不变。", TEST_MS)
        return true
    }

    private fun notify(c: Context, title: String, text: String, duration: Long) {
        if (!notifications(c)) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "夜泊提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        })
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_moon)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentTitle(title).setContentText(text)
            .setTimeoutAfter(duration).setAutoCancel(true).build()
        runCatching { nm.notify(NOTICE, n) }.onFailure { Log.w(TAG, "Notification unavailable", it) }
    }

    private fun record(c: Context, message: String) {
        val line = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")) + "  " + message
        prefs(c).edit().putString("last", line).apply()
        Log.i(TAG, line)
    }

    fun receive(c: Context, intent: Intent) {
        val event = intent.getIntExtra("event", -1)
        val due = intent.getLongExtra("due", 0)
        val now = ZonedDateTime.now()
        val elapsed = now.toInstant().toEpochMilli() - due
        if (due <= 0 || elapsed < 0 || !EnvRepository.loadSettings(c).nightMooring) return
        val minute = NightPlan.minute(now)
        val history = prefs(c)
        if (event in NightPlan.daily) armDaily(c, event, now)
        when (event) {
            NightPlan.END -> {
                cancel(c, RETRY)
                dismiss(c)
                QianliWeatherWidgetProvider.updateAll(c)
                return
            }
            NightPlan.FIVE, NightPlan.ONE -> {
                if (!NightPlan.current(event, minute) || !canInterrupt(c)) return
                val minutes = 1440 - event
                val text = if (hasAdmin(c)) "还有 ${minutes} 分钟锁屏，请保存手头的内容。" else "将到零点，记得放下手机。"
                notify(c, if (minutes == 1) "今日事毕，且听江眠" else "夜深宜眠", text, minutes * 60_000L)
                return
            }
            TEST -> {
                if (history.getLong("test", 0) != due) return
                history.edit().remove("test").apply()
                if (elapsed > 60_000) return
            }
            NightPlan.LOCK -> if (!NightPlan.current(event, minute) || elapsed > 300_000) return
            RETRY -> if (minute >= NightPlan.END || elapsed > 120_000 ||
                history.getString("deferred", null) != now.toLocalDate().toString()) return
            else -> return
        }
        dismiss(c)
        val test = event == TEST
        val date = now.toLocalDate().toString()
        if (!test && history.getString("handled", null) == date) return
        val label = if (test) "试锁" else "夜泊"
        val interactive = c.getSystemService(PowerManager::class.java).isInteractive
        val locked = c.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (!test && interactive && !locked && !canInterrupt(c)) {
            history.edit().putString("deferred", date).apply()
            schedule(c, RETRY, System.currentTimeMillis() + 60_000)
            record(c, "通话期间暂缓锁屏")
            return
        }
        if (!test) history.edit().putString("handled", date).remove("deferred").apply()
        when {
            !interactive || locked -> record(c, "$label · 屏幕已关闭或已锁定")
            !canInterrupt(c) -> record(c, "$label · 通话中，已跳过")
            !hasAdmin(c) -> record(c, "$label · 缺少锁屏授权")
            else -> runCatching {
                c.getSystemService(DevicePolicyManager::class.java).lockNow()
            }.onSuccess {
                record(c, "$label · 已请求系统锁屏")
            }.onFailure { record(c, "$label · 锁屏失败，请检查授权") }
        }
    }

    private fun canInterrupt(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java).isInteractive &&
            !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
            c.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL
}
