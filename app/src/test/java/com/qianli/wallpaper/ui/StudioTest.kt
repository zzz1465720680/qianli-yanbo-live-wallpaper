package com.qianli.wallpaper.ui

import android.content.Context
import android.net.ConnectivityManager
import android.opengl.GLSurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import com.qianli.wallpaper.R
import com.qianli.wallpaper.data.EnvRepository
import com.qianli.wallpaper.data.WeatherType
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSurfaceView

/** The layout test does not start a real GPU thread or apply a wallpaper. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "zh-rCN-w390dp-h860dp-port-xxhdpi", shadows = [StudioTest.Surface::class])
class StudioTest {
    @Implements(GLSurfaceView::class)
    class Surface : ShadowSurfaceView() {
        @Implementation fun setRenderer(@Suppress("UNUSED_PARAMETER") renderer: GLSurfaceView.Renderer) {}
        @Implementation fun setRenderMode(@Suppress("UNUSED_PARAMETER") mode: Int) {}
        @Implementation fun onPause() {}
        @Implementation fun onResume() {}
    }

    private fun visit(view: View, onView: (View) -> Unit) {
        if (view.visibility != View.VISIBLE) return
        onView(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i), onView)
    }

    private fun walkthrough() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        app.getSharedPreferences("qianli_env_prefs", Context.MODE_PRIVATE).edit().clear()
            .putString("weather_type", "RAIN").putLong("last_updated", System.currentTimeMillis())
            .putFloat("humidity", 92f).putFloat("temp_c", 17f).apply()
        val lifecycle = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = lifecycle.get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val metrics = app.resources.displayMetrics
        fun layout() {
            root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        fun labels(): List<TextView> {
            val active = mutableListOf<TextView>()
            visit(root) { if (it is TextView) active.add(it) }
            return active
        }
        fun click(label: String) {
            val button = labels().single { it.isClickable && it.text.toString() == label }
            assertTrue("$label touch target", button.height >= 48 * metrics.density)
            assertTrue("$label width", button.width > 0)
            assertTrue(button.performClick())
            layout()
        }
        try {
            layout()
            click("锁屏")
            click("松亭")
            click("江舟")
            click("天象")
            click("重彩")
            assertEquals(2, EnvRepository.loadSettings(activity).pigmentLevel)
            click("淡彩")
            assertEquals(0, EnvRepository.loadSettings(activity).pigmentLevel)
            click("青绿")
            click("自由试景")
            click("雾锁松亭")
            assertEquals(WeatherType.FOG, EnvRepository.load(activity).weatherType)
            assertEquals(98f, EnvRepository.load(activity).humidity)
            var slider: SeekBar? = null
            visit(root) { if (it is SeekBar && it.contentDescription == "相对湿度") slider = it }
            assertEquals(100, slider!!.max)
            assertEquals(98, slider!!.progress)
            click("冬")
            assertEquals("大雪", EnvRepository.load(activity).solarTerm)
            click("实时天气")
            assertEquals(WeatherType.RAIN, EnvRepository.load(activity).weatherType)
            assertEquals(92f, EnvRepository.load(activity).humidity)
            click("夜色")
            click("月华")
            assertEquals(100, EnvRepository.loadSettings(activity).moonLevel)
            val proof = app.resources.getBoolean(R.bool.standalone_proof)
            assertEquals(!proof, labels().any { it.text.contains("零点锁屏") })
            click("设置")
            assertEquals(!proof, labels().any { it.text.contains("锁屏小字") })
            click("画卷")
            assertTrue(labels().any { it.text == "设为壁纸" })
        } finally {
            lifecycle.pause().stop().destroy()
        }
    }

    @Test fun independentProofDoesNotContainNightPrivilegesOrReceivers() {
        val app = RuntimeEnvironment.getApplication()
        val proof = app.resources.getBoolean(R.bool.standalone_proof)
        assertEquals(proof, app.packageName.endsWith(".proof"))
        @Suppress("DEPRECATION")
        val info = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        val perms = info.requestedPermissions.orEmpty().toSet()
        listOf("POST_NOTIFICATIONS", "SCHEDULE_EXACT_ALARM", "WRITE_SECURE_SETTINGS",
            "RECEIVE_BOOT_COMPLETED").forEach {
            assertEquals(it, !proof, "android.permission.$it" in perms)
        }
        listOf("MooringAdmin", "NightReceiver", "NightScheduler").forEach {
            val type = "com.qianli.wallpaper.night.$it"
            assertEquals(type, !proof, runCatching { Class.forName(type, false, app.classLoader) }.isSuccess)
        }
    }

    @Test fun portraitWalkthrough() = walkthrough()

    @Test @Config(qualifiers = "zh-rCN-w320dp-h630dp-port-xhdpi")
    fun narrowScreenLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        try { walkthrough() } finally { RuntimeEnvironment.setFontScale(1.0f) }
    }
}
