/*
 * Copyright 2026, Mero Launcher
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package app.lawnchair.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.launcher3.Utilities

/**
 * The colour a notification dot takes while the dot colour setting is left on automatic.
 *
 * The colour comes from the app's own icon, so a drawer full of dots reads as the apps they
 * belong to instead of as one accent colour. Extraction runs on a small sample of the icon and
 * the result is cached per package and per drawer background, because the drawer asks for it on
 * every bind. Every colour is pushed through a contrast guard: a pale icon on a pale background
 * would otherwise leave an invisible dot.
 */
object NotificationDotColors {

    /** Packages that keep a resolved colour. The drawer rebinds far more often than it is rebuilt. */
    private const val CACHE_SIZE = 160

    /** Sampling size for the icon. A dot is a few dp across, so 16 pixels is generous. */
    private const val SAMPLE_SIZE = 16

    /** A dot below this contrast against the drawer background stops being a dot. */
    private const val MIN_CONTRAST = 2.0

    private val cache = LruCache<String, Int>(CACHE_SIZE)

    /**
     * The dot colour to draw for [packageName].
     *
     * Returns [fallback] unchanged when a fixed colour is set, when automatic mode cannot be
     * read, or when the icon cannot be sampled, so a failure leaves the previous behaviour.
     */
    fun resolve(context: Context, packageName: String?, icon: Drawable?, fallback: Int): Int {
        if (packageName == null || icon == null) return fallback
        if (!isAutomatic(context)) return fallback
        val background = drawerBackground(context)
        val key = packageName + "|" + background
        cache.get(key)?.let { return it }
        val sampled = sample(icon) ?: return fallback
        val visible = keepVisible(sampled, background)
        cache.put(key, visible)
        return visible
    }

    /** Whether the dot colour setting is left on automatic, which is what draws from the icon. */
    fun isAutomatic(context: Context): Boolean = runCatching {
        PreferenceManager2.getInstance(context).notificationDotColor.firstCached() ==
            ColorOption.Default
    }.getOrDefault(false)

    /** The colour the dots actually sit on, so the guard measures the right background. */
    private fun drawerBackground(context: Context): Int = runCatching {
        ColorUtils.setAlphaComponent(
            getAllAppsBackgroundColor(
                context,
                ColorTokens.AllAppsScrimColor.resolveColor(context),
            ),
            0xFF,
        )
    }.getOrDefault(if (Utilities.isDarkTheme(context)) Color.BLACK else Color.WHITE)

    /** Draws the icon into a small bitmap and returns the colour that stands for it. */
    private fun sample(icon: Drawable): Int? {
        val bitmap = Bitmap.createBitmap(SAMPLE_SIZE, SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val previousBounds = Rect(icon.bounds)
        return try {
            icon.bounds = Rect(0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
            icon.draw(canvas)
            dominant(bitmap)
        } finally {
            icon.bounds = previousBounds
            bitmap.recycle()
        }
    }

    /**
     * The colour that best stands for the icon: the strongest group of colourful pixels, with
     * near-white and near-black pixels ignored so a plate or a shadow does not win. Colourful
     * pixels weigh more than grey ones, which keeps a mostly white icon from resolving to white.
     */
    private fun dominant(bitmap: Bitmap): Int? {
        val weights = FloatArray(4096)
        val reds = FloatArray(4096)
        val greens = FloatArray(4096)
        val blues = FloatArray(4096)
        val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
        bitmap.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
        val hsv = FloatArray(3)
        for (pixel in pixels) {
            if (Color.alpha(pixel) < 200) continue
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            Color.RGBToHSV(red, green, blue, hsv)
            if (hsv[2] < 0.15f) continue
            if (hsv[1] < 0.12f && hsv[2] > 0.90f) continue
            val index = (((red shr 4) shl 8) or ((green shr 4) shl 4) or (blue shr 4))
            val weight = 1f + hsv[1] * 3f
            weights[index] += weight
            reds[index] += red * weight
            greens[index] += green * weight
            blues[index] += blue * weight
        }
        var best = -1
        for (index in weights.indices) {
            if (weights[index] > 0f && (best == -1 || weights[index] > weights[best])) {
                best = index
            }
        }
        if (best == -1) return null
        val weight = weights[best]
        return Color.rgb(
            (reds[best] / weight).toInt(),
            (greens[best] / weight).toInt(),
            (blues[best] / weight).toInt(),
        )
    }

    /** Lifts or deepens [color] until it reads against [background]. */
    private fun keepVisible(color: Int, background: Int): Int {
        val opaque = ColorUtils.setAlphaComponent(color, 0xFF)
        if (ColorUtils.calculateContrast(opaque, background) >= MIN_CONTRAST) return opaque
        val towardsLight = ColorUtils.calculateLuminance(background) < 0.5
        val target = if (towardsLight) Color.WHITE else Color.BLACK
        var result = opaque
        repeat(24) {
            result = ColorUtils.blendARGB(result, target, 0.15f)
            if (ColorUtils.calculateContrast(result, background) >= MIN_CONTRAST) return result
        }
        return result
    }
}
