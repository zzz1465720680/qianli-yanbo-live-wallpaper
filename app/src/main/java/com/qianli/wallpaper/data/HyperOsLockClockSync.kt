package com.qianli.wallpaper.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import org.json.JSONObject

/**
 * Keeps HyperOS lockscreen secondary clock lines (e.g. "周三上午 / 12月16日 8:34" in 东方美学C)
 * legible across Qianli's live day/night cycle without darkening the mountain mist:
 *   - Daytime: deep Song ochre (#823C26) for crisp contrast over bright silk mist
 *   - Night / Storm: warm light gold (#FFBB37) matching the original accent over indigo peaks
 *
 * Requires a one-time user-authorized ADB grant of WRITE_SECURE_SETTINGS.
 * Safe no-op if permission is absent or lockscreen JSON is unavailable.
 */
object HyperOsLockClockSync {

    private const val TAG = "QianliLockClockSync"
    private const val KEY_LOCKSCREEN_INFO = "constant_lockscreen_info"
    private const val KEY_TEMPLATE_EDITOR_INFO = "constant_template_editor_info"

    const val DAY_SECONDARY_COLOR: Int = 0xFF823C26.toInt()   // 深赭色 (day contrast ~5.44:1)
    const val NIGHT_SECONDARY_COLOR: Int = 0xFFFFBB37.toInt() // 浅金色 (original -17609, night contrast ~5.32:1)

    fun hasPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    @JvmStatic
    fun sync(context: Context, state: EnvState, settings: InteractionSettings = EnvRepository.loadSettings(context)): Boolean {
        if (!settings.lockClockAutoTintEnabled) return false
        if (!hasPermission(context)) return false

        val targetColor = if (state.useLightInk) NIGHT_SECONDARY_COLOR else DAY_SECONDARY_COLOR
        val resolver = context.contentResolver
        var changed = false

        runCatching {
            val rawLock = Settings.Secure.getString(resolver, KEY_LOCKSCREEN_INFO)
            if (!rawLock.isNullOrBlank()) {
                val root = JSONObject(rawLock)
                val clock = root.optJSONObject("clockInfo")
                if (clock != null && clock.optString("templateId").isNotBlank()) {
                    val curColor = clock.optInt("secondaryColor", 0)
                    val curAuto = clock.optBoolean("isAutoSecondaryColor", false)
                    if (curColor != targetColor || curAuto) {
                        clock.put("secondaryColor", targetColor)
                        clock.put("isAutoSecondaryColor", false)
                        Settings.Secure.putString(resolver, KEY_LOCKSCREEN_INFO, root.toString())
                        changed = true
                    }
                }
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed syncing $KEY_LOCKSCREEN_INFO: ${t.message}")
        }

        runCatching {
            val rawEditor = Settings.Secure.getString(resolver, KEY_TEMPLATE_EDITOR_INFO)
            if (!rawEditor.isNullOrBlank()) {
                val root = JSONObject(rawEditor)
                val lockInfo = root.optJSONObject("lockscreenInfo")
                val clock = lockInfo?.optJSONObject("clockInfo")
                if (clock != null && clock.optString("templateId").isNotBlank()) {
                    val curColor = clock.optInt("secondaryColor", 0)
                    val curAuto = clock.optBoolean("isAutoSecondaryColor", false)
                    if (curColor != targetColor || curAuto) {
                        clock.put("secondaryColor", targetColor)
                        clock.put("isAutoSecondaryColor", false)
                        Settings.Secure.putString(resolver, KEY_TEMPLATE_EDITOR_INFO, root.toString())
                        changed = true
                    }
                }
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed syncing $KEY_TEMPLATE_EDITOR_INFO: ${t.message}")
        }

        if (changed) {
            Log.i(TAG, "Synced HyperOS lockscreen secondaryColor -> ${String.format("#%08X", targetColor)} (useLightInk=${state.useLightInk})")
        }
        return changed
    }
}
