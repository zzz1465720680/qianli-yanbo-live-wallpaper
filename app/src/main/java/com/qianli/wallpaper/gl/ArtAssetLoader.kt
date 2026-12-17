package com.qianli.wallpaper.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import kotlin.math.cos
import kotlin.math.sin

data class LoadedArtPack(
    val farTexId: Int,
    val midTexId: Int,
    val nearTexId: Int,
    val maskEnvTexId: Int,
    val maskEmissiveTexId: Int,
    val noiseTexId: Int,
    val farAspect: Float,
    val midAspect: Float,
    val usingRealArt: Boolean
) {
    fun release() {
        val ids = intArrayOf(farTexId, midTexId, nearTexId, maskEnvTexId, maskEmissiveTexId, noiseTexId)
        GLES30.glDeleteTextures(ids.size, ids, 0)
    }
}

object ArtAssetLoader {
    private const val TAG = "QianliArtLoader"
    private const val ART_DIR = "art"

    fun loadAll(context: Context): LoadedArtPack {
        var realCount = 0

        val farBmp = loadAssetBitmap(context, "$ART_DIR/far_mountains.webp", premultiplied = false)
            ?.also { realCount++ } ?: generateFallbackFar()
        val midBmp = loadAssetBitmap(context, "$ART_DIR/mid_scroll.webp", premultiplied = false)
            ?.also { realCount++ } ?: generateFallbackMid()
        val nearBmp = loadAssetBitmap(context, "$ART_DIR/near_framing.webp", premultiplied = false)
            ?.also { realCount++ } ?: generateFallbackNear()
        val maskEnvBmp = loadAssetBitmap(context, "$ART_DIR/mid_mask_env.webp", premultiplied = false)
            ?.also { realCount++ } ?: generateFallbackMaskEnv()
        val maskEmissiveBmp = loadAssetBitmap(context, "$ART_DIR/mid_mask_emissive.webp", premultiplied = false)
            ?.also { realCount++ } ?: generateFallbackMaskEmissive()
        val noiseBmp = loadAssetBitmap(context, "$ART_DIR/noise_lut.png", premultiplied = false)
            ?.also { realCount++ } ?: generateSeamlessNoiseLut()

        val farAspect = farBmp.width.toFloat() / farBmp.height.coerceAtLeast(1)
        val midAspect = midBmp.width.toFloat() / midBmp.height.coerceAtLeast(1)

        Log.i(TAG, "Loaded art pack: $realCount/6 real assets (far=${farBmp.width}x${farBmp.height}, mid=${midBmp.width}x${midBmp.height})")

        val farId = uploadTexture(farBmp, repeat = false, useMipmap = true)
        val midId = uploadTexture(midBmp, repeat = false, useMipmap = true)
        val nearId = uploadTexture(nearBmp, repeat = false, useMipmap = true)
        val maskEnvId = uploadTexture(maskEnvBmp, repeat = false, useMipmap = false)
        val maskEmissiveId = uploadTexture(maskEmissiveBmp, repeat = false, useMipmap = false)
        val noiseId = uploadTexture(noiseBmp, repeat = true, useMipmap = false)

        farBmp.recycle()
        midBmp.recycle()
        nearBmp.recycle()
        maskEnvBmp.recycle()
        maskEmissiveBmp.recycle()
        noiseBmp.recycle()

        return LoadedArtPack(
            farTexId = farId,
            midTexId = midId,
            nearTexId = nearId,
            maskEnvTexId = maskEnvId,
            maskEmissiveTexId = maskEmissiveId,
            noiseTexId = noiseId,
            farAspect = farAspect,
            midAspect = midAspect,
            usingRealArt = realCount >= 4
        )
    }

    private fun loadAssetBitmap(context: Context, path: String, premultiplied: Boolean): Bitmap? {
        return try {
            context.assets.open(path).use { stream ->
                val opts = BitmapFactory.Options().apply {
                    inScaled = false
                    inPremultiplied = premultiplied
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun uploadTexture(bmp: Bitmap, repeat: Boolean, useMipmap: Boolean): Int {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        val id = tex[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            if (useMipmap) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        if (useMipmap) {
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return id
    }

    // -------------------------------------------------------------------------
    // Procedural Song Celadon Fallback Assets (used only if assets/art/* absent)
    // -------------------------------------------------------------------------
    private fun generateFallbackFar(): Bitmap {
        val w = 900
        val h = 1356
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, h * 0.34f, 0f, h * 0.72f,
            intArrayOf(Color.argb(235, 114, 150, 146), Color.argb(195, 165, 184, 176), Color.argb(0, 195, 205, 198)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        val path = Path().apply {
            moveTo(0f, h * 0.72f)
            lineTo(0f, h * 0.49f)
            cubicTo(w * 0.16f, h * 0.36f, w * 0.28f, h * 0.48f, w * 0.44f, h * 0.42f)
            cubicTo(w * 0.58f, h * 0.35f, w * 0.72f, h * 0.45f, w * 0.86f, h * 0.38f)
            lineTo(w.toFloat(), h * 0.46f)
            lineTo(w.toFloat(), h * 0.72f)
            close()
        }
        c.drawPath(path, p)
        return bmp
    }

    private fun generateFallbackMid(): Bitmap {
        val w = 1480
        val h = 1356
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // S-curve celadon mountain range (left bank + right hero peninsula)
        p.shader = LinearGradient(
            0f, h * 0.42f, 0f, h * 0.82f,
            intArrayOf(Color.rgb(66, 110, 99), Color.rgb(44, 78, 74), Color.rgb(34, 58, 60)),
            null,
            Shader.TileMode.CLAMP
        )
        val mtn = Path().apply {
            moveTo(0f, h * 0.75f)
            lineTo(0f, h * 0.54f)
            cubicTo(w * 0.14f, h * 0.45f, w * 0.26f, h * 0.58f, w * 0.38f, h * 0.62f)
            cubicTo(w * 0.50f, h * 0.66f, w * 0.62f, h * 0.56f, w * 0.74f, h * 0.48f)
            cubicTo(w * 0.86f, h * 0.42f, w * 0.94f, h * 0.52f, w.toFloat(), h * 0.56f)
            lineTo(w.toFloat(), h * 0.75f)
            close()
        }
        c.drawPath(mtn, p)

        // Calm S-curve ink-celadon river across bottom 35%
        p.shader = LinearGradient(
            0f, h * 0.64f, 0f, h.toFloat(),
            intArrayOf(Color.rgb(122, 152, 148), Color.rgb(74, 108, 112), Color.rgb(42, 66, 74)),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, h * 0.64f, w.toFloat(), h.toFloat(), p)

        // Solitary boat on Left scroll (Page 1) & miniature pavilion on Right scroll (Page 2)
        p.shader = null
        p.color = Color.rgb(54, 42, 36)
        c.drawOval(w * 0.23f, h * 0.76f, w * 0.31f, h * 0.785f, p)
        // Pavilion roof on right peninsula
        val roof = Path().apply {
            moveTo(w * 0.70f, h * 0.62f)
            lineTo(w * 0.74f, h * 0.585f)
            lineTo(w * 0.78f, h * 0.62f)
            close()
        }
        c.drawPath(roof, p)
        return bmp
    }

    private fun generateFallbackNear(): Bitmap {
        val s = 512
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 32, 54, 52)
            strokeWidth = 6f
            style = Paint.Style.STROKE
        }
        // Subtle top-left branch & bottom reeds
        c.drawLine(0f, 35f, 110f, 75f, p)
        c.drawLine(s.toFloat(), 45f, s - 105f, 82f, p)
        return bmp
    }

    private fun generateFallbackMaskEnv(): Bitmap {
        val w = 740
        val h = 678
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val p = Paint()
        // R = Foliage band along mountains
        p.color = Color.rgb(185, 150, 0)
        c.drawRect(0f, h * 0.46f, w.toFloat(), h * 0.64f, p)
        // B = River water
        p.color = Color.rgb(0, 0, 240)
        c.drawRect(0f, h * 0.64f, w.toFloat(), h.toFloat(), p)
        return bmp
    }

    private fun generateFallbackMaskEmissive(): Bitmap {
        val s = 256
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Boat bow lantern (Page 1)
        p.shader = RadialGradient(s * 0.27f, s * 0.77f, 14f, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
        c.drawCircle(s * 0.27f, s * 0.77f, 14f, p)
        // Pavilion lantern (Page 2)
        p.shader = RadialGradient(s * 0.74f, s * 0.625f, 16f, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
        c.drawCircle(s * 0.74f, s * 0.625f, 16f, p)
        return bmp
    }

    private fun generateSeamlessNoiseLut(): Bitmap {
        val s = 256
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val px = IntArray(s * s)
        val twoPi = (Math.PI * 2.0)
        for (y in 0 until s) {
            val v = y.toDouble() / s
            for (x in 0 until s) {
                val u = x.toDouble() / s
                // Smooth tileable multi-harmonic value field (R & G decorrelated)
                val rVal = 0.5 +
                    0.22 * sin(twoPi * (u * 2.0 + v * 1.0)) * cos(twoPi * (v * 2.0 - u * 1.0)) +
                    0.15 * sin(twoPi * (u * 4.0 - v * 3.0) + 1.1) +
                    0.10 * cos(twoPi * (u * 7.0 + v * 5.0) + 2.3)
                val gVal = 0.5 +
                    0.22 * cos(twoPi * (u * 3.0 - v * 2.0) + 0.6) * sin(twoPi * (v * 3.0 + u * 2.0)) +
                    0.15 * cos(twoPi * (u * 5.0 + v * 4.0) + 1.9) +
                    0.10 * sin(twoPi * (u * 8.0 - v * 6.0) + 0.4)
                val r = (rVal.coerceIn(0.0, 1.0) * 255.0).toInt()
                val g = (gVal.coerceIn(0.0, 1.0) * 255.0).toInt()
                px[y * s + x] = Color.argb(255, r, g, r)
            }
        }
        bmp.setPixels(px, 0, s, 0, 0, s, s)
        return bmp
    }
}
