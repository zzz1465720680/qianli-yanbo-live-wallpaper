package com.qianli.wallpaper.ui

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.qianli.wallpaper.night.NightScheduler

/** Only regular builds can open a night-permission prompt or schedule a lock. */
internal object NightOptions {
    fun sync(activity: MainActivity) = NightScheduler.sync(activity)

    private fun MainActivity.openNightSetting(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "请在系统设置中打开对应选项", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openUsageSettings(activity: MainActivity) =
        activity.openNightSetting(Intent("com.xiaomi.misettings.healthy.home").setPackage("com.xiaomi.misettings"))

    fun populate(
        activity: MainActivity,
        nightStatus: TextView,
        nightActions: LinearLayout,
        refreshNight: Runnable,
        action: (String, () -> Unit) -> Unit
    ) = with(activity) {
        val admin = NightScheduler.hasAdmin(this)
        val precise = NightScheduler.exact(this)
        val notices = NightScheduler.notifications(this)
        val testing = NightScheduler.testing(this)
        val last = NightScheduler.last(this)
        nightStatus.text = buildString {
            append(when {
                !admin -> "尚未授权锁屏"
                !precise -> "未授权精确定时，零点可能延迟"
                testing -> "即将试锁，可在下方取消"
                else -> "每天 00:00 锁屏一次 · 试景不影响定时"
            })
            if (!notices) append("\n提醒通知未开启")
            if (last.isNotBlank()) append("\n$last")
        }
        if (!admin) action("允许夜泊锁屏") {
            openNightSetting(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, NightScheduler.admin(activity))
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "只用于零点锁屏和你主动发起的试锁。解锁需要原有密码或图案。")
            })
        }
        if (!precise) action("允许精确定时") {
            openNightSetting(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        if (!notices) action("开启睡前提醒") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 704)
            } else openNightSetting(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        if (testing) {
            action("取消试锁") {
                NightScheduler.cancelTest(this)
                refreshNight.run()
            }
            nightActions.postDelayed(refreshNight, 1000)
        } else if (admin && precise) action("试锁一次") {
            AlertDialog.Builder(this).setTitle("20 秒后锁屏一次")
                .setMessage("请先保存内容。试锁后需用手机原有密码或图案解锁，日常时段不变。")
                .setPositiveButton("开始试锁") { _, _ ->
                    if (!NightScheduler.startTest(this)) Toast.makeText(this, "请检查锁屏与精确定时授权", Toast.LENGTH_SHORT).show()
                    refreshNight.run()
                }.setNegativeButton("取消", null).show()
        }
        Unit
    }
}
