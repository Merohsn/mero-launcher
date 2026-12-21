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
 * every bind.
 *
 * The dot is drawn over the icon, so the icon's own plate is the surface it has to read against.
 * A dark or saturated plate gets a pale tint of the icon colour, which is what makes the dot look
 * like a lighter shade of its app rather than a hole in it. A light plate cannot carry a pale
 * tint, so there the icon colour is deepened just enough to be seen. Neither case is ever pushed
 * towards black: the previous guard measured against the drawer as well, and on a dark drawer
 * that requirement could not be met by any colour, so it darkened solid-colour icons to black.
 */
object NotificationDotColors {

    /** Packages that keep a resolved colour. The drawer rebinds far more often than it is rebuilt. */
    private const val CACHE_SIZE = 160

    /** Sampling size for the icon. A dot is a few dp across, so 16 pixels is generous. */
    private const val SAMPLE_SIZE = 16

    /** A dot below this contrast against a light plate stops being a dot. */
    private const val MIN_CONTRAST = 2.0

    /** A plate at or above this luminance is light, so the dot is deepened instead of paled. */
    private const val LIGHT_PLATE_LUMINANCE = 0.55f

    /** How much lighter a pale dot has to sit than the plate it is drawn on. */
    private const val MIN_LUMINANCE_GAP = 0.12f

    /** How far a pale dot is lifted above the icon colour's own lightness. */
    private const val PALE_LIFT = 0.30f
    private const val PALE_MIN_LIGHTNESS = 0.72f
    private const val PALE_MAX_LIGHTNESS = 0.90f

    /** Below this saturation a colour has no hue worth keeping, so the dot stays neutral. */
    private const val NEUTRAL_SATURATION = 0.12f

    /** Step limits, so a colour that cannot reach its target still stops at a sane place. */
    private const val MAX_DEEPEN_STEPS = 20
    private const val MAX_PALE_STEPS = 10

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
        val (sampled, plateColor) = analyse(icon)
        if (sampled == null) return fallback
        val visible = readable(sampled, plateColor ?: background)
        cache.put(key, visible)
        return visible
    }

    /** Whether the dot colour setting is left on automatic, which is what draws from the icon. */
    fun isAutomatic(context: Context): Boolean = runCatching {
        PreferenceManager2.getInstance(context).notificationDotColor.firstCached() ==
            ColorOption.Default
    }.getOrDefault(false)

    /** The colour a dot sits on when the icon has no plate of its own. */
    private fun drawerBackground(context: Context): Int = runCatching {
        ColorUtils.setAlphaComponent(
            getAllAppsBackgroundColor(
                context,
                ColorTokens.AllAppsScrimColor.resolveColor(context),
            ),
            0xFF,
        )
    }.getOrDefault(if (Utilities.isDarkTheme(context)) Color.BLACK else Color.WHITE)

    /**
     * Draws the icon once into a small bitmap and returns the colour that stands for it, together
     * with the colour of its own plate. Null plate means the icon has no opaque edge.
     */
    private fun analyse(icon: Drawable): Pair<Int?, Int?> {
        val bitmap = Bitmap.createBitmap(SAMPLE_SIZE, SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val previousBounds = Rect(icon.bounds)
        return try {
            icon.bounds = Rect(0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
            icon.draw(canvas)
            dominant(bitmap) to edgeColor(bitmap)
        } finally {
            icon.bounds = previousBounds
            bitmap.recycle()
        }
    }

    /**
     * The colour of the icon's own plate, taken from its edge: the dot is drawn on the icon, not on
     * the drawer, so a white plate needs a dot that reads against white. Null when the icon has no
     * opaque edge, which leaves the drawer background as the only thing to read against.
     */
    private fun edgeColor(bitmap: Bitmap): Int? {
        val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
        bitmap.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
        val counts = HashMap<Int, Int>()
        for (y in 0 until SAMPLE_SIZE) {
            for (x in 0 until SAMPLE_SIZE) {
                val onEdge = x < 2 || y < 2 || x >= SAMPLE_SIZE - 2 || y >= SAMPLE_SIZE - 2
                if (!onEdge) continue
                val pixel = pixels[y * SAMPLE_SIZE + x]
                if (Color.alpha(pixel) < 200) continue
                val key = Color.rgb(
                    (Color.red(pixel) / 16) * 16,
                    (Color.green(pixel) / 16) * 16,
                    (Color.blue(pixel) / 16) * 16,
                )
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        return counts.maxByOrNull { it.value }?.key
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

    /**
     * The colour the dot is actually drawn in: [color] adjusted so it reads against [surface], the
     * plate of the icon the dot sits on.
     *
     * A dark or saturated plate takes a pale tint of the icon colour, lifted until it sits clearly
     * above the plate. A light plate takes the icon colour deepened just enough to be seen. The
     * darkening stops as soon as it is readable, so no icon can end up with a black dot.
     */
    private fun readable(color: Int, surface: Int): Int {
        val surfaceLuminance = ColorUtils.calculateLuminance(surface)
        if (surfaceLuminance >= LIGHT_PLATE_LUMINANCE) {
            var candidate = color
            repeat(MAX_DEEPEN_STEPS) {
                if (ColorUtils.calculateContrast(candidate, surface) >= MIN_CONTRAST) {
                    return candidate
                }
                candidate = ColorUtils.blendARGB(candidate, Color.BLACK, 0.10f)
            }
            return candidate
        }

        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        if (hsl[1] < NEUTRAL_SATURATION) {
            // A grey or black icon has no hue to keep, so the dot is a light neutral instead.
            var neutral = ColorUtils.blendARGB(color, Color.WHITE, 0.72f)
            repeat(MAX_PALE_STEPS) {
                if (ColorUtils.calculateLuminance(neutral) - surfaceLuminance >= MIN_LUMINANCE_GAP) {
                    return neutral
                }
                neutral = ColorUtils.blendARGB(neutral, Color.WHITE, 0.15f)
            }
            return neutral
        }

        val saturation = (hsl[1] * 0.85f).coerceIn(0.22f, 0.92f)
        var lightness = (hsl[2] + PALE_LIFT).coerceIn(PALE_MIN_LIGHTNESS, PALE_MAX_LIGHTNESS)
        var pale = ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation, lightness))
        repeat(MAX_PALE_STEPS) {
            if (ColorUtils.calculateLuminance(pale) - surfaceLuminance >= MIN_LUMINANCE_GAP) {
                return pale
            }
            lightness = (lightness + 0.03f).coerceAtMost(0.96f)
            pale = ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation, lightness))
        }
        return pale
    }

}
