/*
 * Copyright 2021, Lawnchair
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

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_CANCEL_CURRENT
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.util.Size
import android.view.View
import android.widget.TextView
import androidx.compose.ui.util.lerp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.luminance
import androidx.core.os.UserManagerCompat
import app.lawnchair.allapps.DrawerTextColor
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.theme.color.tokens.ColorTokens
import app.lawnchair.wallpaper.WallpaperColorsCompat
import app.lawnchair.wallpaper.WallpaperManagerCompat
import com.android.launcher3.BaseActivity
import com.android.launcher3.BuildConfig
import com.android.launcher3.Flags
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Themes
import com.android.launcher3.views.ActivityContext
import com.android.systemui.shared.system.QuickStepContract
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import org.json.JSONArray

fun <T, A> ensureOnMainThread(creator: (A) -> T): (A) -> T = { it ->
    if (Looper.myLooper() == Looper.getMainLooper()) {
        creator(it)
    } else {
        try {
            MAIN_EXECUTOR.submit(Callable { creator(it) }).get()
        } catch (e: InterruptedException) {
            throw RuntimeException(e)
        } catch (e: ExecutionException) {
            throw RuntimeException(e)
        }
    }
}

fun <T> useApplicationContext(creator: (Context) -> T): (Context) -> T = { it ->
    creator(it.applicationContext)
}

fun restartLauncher(context: Context) {
    val pm = context.packageManager
    var intent: Intent? = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val componentName = intent!!.resolveActivity(pm)
    if (context.packageName != componentName.packageName) {
        // Restart through a home-category intent pinned to our own package instead of
        // PackageManager.getLaunchIntentForPackage(), which builds a CATEGORY_LAUNCHER
        // (standard-typed) intent to the home activity. Some Android 8-10 OEM ROMs react
        // to that launch by trying to re-type the home task and killing the app with
        // RemoteServiceException("Can't change activity type once set: …
        // mActivityType=home} activityType=standard") via SCHEDULE_CRASH, which cannot
        // be caught. The resolved activity and flags are unchanged: NEW_TASK was already
        // implied by the launch intent, CLEAR_TOP stays.
        intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    restartLauncher(context, intent)
}

fun restartLauncher(context: Context, intent: Intent?) {
    context.startActivity(intent)

    // Create a pending intent so the application is restarted after System.exit(0) was called.
    // We use an AlarmManager to call this intent in 100ms
    val mPendingIntent =
        PendingIntent.getActivity(context, 0, intent, FLAG_CANCEL_CURRENT or FLAG_IMMUTABLE)
    val mgr = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    mgr[AlarmManager.RTC, System.currentTimeMillis() + 100] = mPendingIntent

    // Kill the application
    killLauncher()
}

fun killLauncher() {
    exitProcess(0)
}

fun getPrefsIfUnlocked(context: Context): PreferenceManager? {
    return if (UserManagerCompat.isUserUnlocked(context)) {
        PreferenceManager.getInstance(context)
    } else {
        null
    }
}

fun getWindowCornerRadius(context: Context): Float {
    val prefs = getPrefsIfUnlocked(context)
    return when {
        prefs?.overrideWindowCornerRadius?.get() == true -> prefs.windowCornerRadius.get().toFloat()
        Utilities.ATLEAST_Q -> QuickStepContract.getWindowCornerRadius(context)
        else -> 0.0f
    }
}

fun supportsRoundedCornersOnWindows(context: Context): Boolean {
    val prefs = getPrefsIfUnlocked(context)

    return when {
        prefs?.overrideWindowCornerRadius?.get() == true -> true
        Utilities.ATLEAST_Q -> QuickStepContract.supportsRoundedCornersOnWindows(context.resources)
        else -> false
    }
}

fun overrideAllAppsTextColor(textView: TextView) {
    textView.setTextColor(allAppsTextColor(textView.context))
}

/**
 * Colour for every piece of text in the drawer: app labels, the All apps label, the section
 * letters and the alphabet rail.
 *
 * It is chosen from what is actually behind the text, not from the theme, so a translucent
 * drawer over a light wallpaper gets dark text even when the launcher theme is dark.
 */
fun allAppsTextColor(context: Context): Int =
    if (drawerIsLight(context)) DRAWER_TEXT_ON_LIGHT else DRAWER_TEXT_ON_DARK

/**
 * Whether the drawer reads as light, and so takes dark text.
 *
 * The drawer is translucent by default, so most of what is behind the text is the wallpaper. The
 * platform already answers whether dark text reads over it, and that answer is used while the
 * wallpaper shows through. The drawer's own tint only wins where it is opaque enough to be what is
 * actually seen. With no wallpaper colours to ask about, the composite of tint over wallpaper is
 * used as before.
 */
private fun drawerIsLight(context: Context): Boolean {
    when (PreferenceManager2.getInstance(context).drawerTextColor.firstCached()) {
        DrawerTextColor.DARK -> return true
        DrawerTextColor.LIGHT -> return false
        DrawerTextColor.AUTO -> Unit
    }
    val opacity = PreferenceManager.getInstance(context).drawerOpacity.get()
    val tint = ColorUtils.setAlphaComponent(
        getAllAppsBaseColor(context, ColorTokens.AllAppsScrimColor.resolveColor(context)),
        0xFF,
    )
    val tintIsLight = ColorUtils.calculateLuminance(tint) > TEXT_DARK_BELOW
    if (opacity >= TINT_DOMINANT_OPACITY) {
        // Almost nothing of the wallpaper shows, so the tint is the background.
        return tintIsLight
    }
    val colors = runCatching {
        WallpaperManagerCompat.INSTANCE.get(context).wallpaperColors
    }.getOrNull() ?: return ColorUtils.calculateLuminance(effectiveDrawerBackground(context)) >
        TEXT_DARK_BELOW

    val composite = ColorUtils.compositeColors(
        getAllAppsBackgroundColor(context, ColorTokens.AllAppsScrimColor.resolveColor(context)),
        colors.primaryColor,
    )
    val compositeIsLight = ColorUtils.calculateLuminance(composite) > TEXT_DARK_BELOW
    if (opacity >= TINT_LEADING_OPACITY && compositeIsLight == tintIsLight) {
        // A strong tint that agrees with what is composited is doing the work, not the wallpaper.
        return compositeIsLight
    }
    return (colors.colorHints and WallpaperColorsCompat.HINT_SUPPORTS_DARK_TEXT) != 0
}

/**
 * The colour the drawer's text actually sits on: the drawer's tint, at the opacity it is drawn
 * with, over the wallpaper underneath it. A translucent drawer over a light wallpaper is light,
 * however dark its tint is, and the text has to follow what is seen rather than the tint.
 */
private fun effectiveDrawerBackground(context: Context): Int {
    val tint = getAllAppsBackgroundColor(
        context,
        ColorTokens.AllAppsScrimColor.resolveColor(context),
    )
    val wallpaper = runCatching {
        WallpaperManagerCompat.INSTANCE.get(context).wallpaperColors?.primaryColor
    }.getOrNull() ?: return ColorUtils.setAlphaComponent(tint, 0xFF)
    return ColorUtils.compositeColors(tint, wallpaper)
}

/** Dark text on a light drawer, light text on a dark one. */
private const val DRAWER_TEXT_ON_LIGHT = 0xFF121212.toInt()
private const val DRAWER_TEXT_ON_DARK = 0xFFFFFFFF.toInt()

/**
 * Luminance where black text starts to read better than white: the crossover point of the two
 * contrasts, not the middle of the scale. A mid grey drawer takes dark text.
 */
private const val TEXT_DARK_BELOW = 0.179

/** Above this the drawer is its own colour and the wallpaper barely shows through. */
private const val TINT_DOMINANT_OPACITY = 0.85f

/** Above this a tint that agrees with the composite is the stronger signal of the two. */
private const val TINT_LEADING_OPACITY = 0.6f

/** Fill colour of the fast-scroll letter bubble: light on a dark drawer, dark on a light one. */
fun fastScrollPopupFillColor(context: Context): Int =
    if (drawerBackgroundLuminance(context) > 0.5) POPUP_FILL_ON_LIGHT else POPUP_FILL_ON_DARK

/** Letter colour inside the fast-scroll letter bubble, readable on its own fill. */
fun fastScrollPopupTextColor(context: Context): Int =
    if (drawerBackgroundLuminance(context) > 0.5) Color.WHITE else Color.BLACK

private fun drawerBackgroundLuminance(context: Context): Double =
    if (drawerIsLight(context)) 1.0 else 0.0

/**
 * Background the rail's accent is measured against. A forced text colour means the background is
 * whatever that colour needs, so the rail keeps reading with the labels.
 */
private fun drawerContrastBackground(context: Context): Int =
    when (PreferenceManager2.getInstance(context).drawerTextColor.firstCached()) {
        DrawerTextColor.DARK -> 0xFFFFFFFF.toInt()
        DrawerTextColor.LIGHT -> 0xFF000000.toInt()
        DrawerTextColor.AUTO -> effectiveDrawerBackground(context)
    }

private const val POPUP_FILL_ON_DARK = 0xFFFFFFFF.toInt()
private const val POPUP_FILL_ON_LIGHT = 0xFF1C1C1E.toInt()

/** Colours the alphabet rail, its thumb pill and the letter circle are drawn with. */
data class AlphabetRailColors(
    /** Held letter on the rail. */
    val accent: Int,
    /** Fill of the held letter circle: the accent's light tint, not the solid accent. */
    val circleFill: Int,
    /** Letter inside the circle: a dark shade of the accent. */
    val circleLetter: Int,
    /** Every letter that is not held. */
    val muted: Int,
    /** Base colour of the thumb pill, drawn at 40% while the list scrolls. */
    val pill: Int,
)

/**
 * Colours for the alphabet rail. The drawer background can be any colour, so the accent is only
 * used where it still reads against that background; otherwise the contrast-aware label colour
 * stands in for it.
 */
fun alphabetRailColors(context: Context): AlphabetRailColors {
    val background = drawerContrastBackground(context)
    val accent = Themes.getColorAccent(context)
    val label = allAppsTextColor(context)
    val accentReads = ColorUtils.calculateContrast(accent, background) >= MIN_ACCENT_CONTRAST
    val accentColor = if (accentReads) accent else label

    // The circle is the drawer background itself. It separates from the list by its shadow and by
    // the letter inside it, not by being a different fill, so it can never clash with the wallpaper
    // or with the drawer colour he picked.
    val circleFill = background
    val circleLetter = if (ColorUtils.calculateContrast(Color.WHITE, circleFill)
        >= ColorUtils.calculateContrast(Color.BLACK, circleFill)
    ) {
        Color.WHITE
    } else {
        Color.BLACK
    }

    val mutedBase = Themes.getAttrColor(context, android.R.attr.textColorSecondary)
    val muted = if (ColorUtils.calculateContrast(mutedBase, background) >= MIN_ACCENT_CONTRAST) {
        mutedBase
    } else {
        ColorUtils.setAlphaComponent(label, 180)
    }
    return AlphabetRailColors(accentColor, circleFill, circleLetter, muted, accentColor)
}

private const val MIN_ACCENT_CONTRAST = 3.0

/**
 * Mero Launcher: width kept free on the right of the drawer for the alphabet rail, or 0 when the
 * rail is not shown.
 */
fun alphabetRailInsetPx(context: Context): Int {
    if (!Flags.letterFastScroller() || !alphabetRailEnabled(context)) {
        return 0
    }
    return context.resources.getDimensionPixelSize(R.dimen.mero_alphabet_rail_inset)
}

/**
 * Mero Launcher: the rail shows with the alphabetical section headers, and on the plain list when
 * its own switch is on.
 */
fun alphabetRailEnabled(context: Context): Boolean {
    val prefs = PreferenceManager2.getInstance(context)
    return prefs.drawerSections.firstCached() ||
        prefs.drawerLetterRailWithoutSections.firstCached()
}

@Suppress("UNCHECKED_CAST")
fun <T> JSONArray.toArrayList(): ArrayList<T> {
    val arrayList = ArrayList<T>()
    for (i in (0 until length())) {
        arrayList.add(get(i) as T)
    }
    return arrayList
}

val kotlinxJson = Json {
    ignoreUnknownKeys = true
}

@SuppressLint("DiscouragedApi")
private val pendingIntentTagId =
    Resources.getSystem().getIdentifier("pending_intent_tag", "id", "android")

val View?.pendingIntent get() = this?.getTag(pendingIntentTagId) as? PendingIntent

fun getFolderPreviewAlpha(context: Context): Int {
    val prefs2 = PreferenceManager2.getInstance(context)
    return (prefs2.folderPreviewBackgroundOpacity.firstCached() * 255).toInt()
}

fun getFolderBackgroundAlpha(context: Context): Int {
    val prefs2 = PreferenceManager2.getInstance(context)
    return (prefs2.folderBackgroundOpacity.firstCached() * 255).toInt()
}

/**
 * Custom folder color from preferences, or `0` when the theme default should be used.
 *
 * Note: pure black (`#FF000000`) is a valid custom color and is not treated as default.
 */
fun getCustomFolderColor(context: Context): Int {
    val prefs2 = PreferenceManager2.getInstance(context)
    val option = prefs2.folderColor.firstCached()
    val entry = option.colorPreferenceEntry
    // lightColor is the sentinel for "use the theme default" (0). darkColor is always non-zero
    // (it falls back to lightenColor()), so the default check must be made on lightColor first.
    val lightColor = entry.lightColor(context)
    if (lightColor == 0) return 0
    // A colour the user picked by hand is used exactly as picked. Only the dynamic sources
    // (system accent, wallpaper) carry a meaningful separate dark variant.
    if (option is ColorOption.CustomColor) return lightColor
    return if (Utilities.isDarkTheme(context)) entry.darkColor(context) else lightColor
}

/** Closed-folder preview circle color (includes preview opacity). */
fun resolveFolderPreviewColor(context: Context): Int {
    val custom = getCustomFolderColor(context)
    val base = if (custom != 0) {
        custom
    } else {
        ColorTokens.FolderPreviewColor.resolveColor(context)
    }
    return ColorUtils.setAlphaComponent(base, getFolderPreviewAlpha(context))
}

/**
 * Open-folder background fill color.
 * Opacity is applied separately via [getFolderBackgroundAlpha] on the drawable.
 */
fun resolveFolderBackgroundColor(context: Context): Int {
    val custom = getCustomFolderColor(context)
    return if (custom != 0) {
        custom
    } else {
        ColorTokens.FolderBackgroundColor.resolveColor(context)
    }
}

/** Get the actual folder anim duration with user's speed setting applied in milliseconds */
fun getFolderAnimDuration(context: Context): Int {
    val prefs2 = PreferenceManager2.getInstance(context)
    val speed = prefs2.folderAnimationSpeed.firstCached(prefs2)
    val baseDuration = context.resources.getInteger(R.integer.config_materialFolderExpandDuration)
    return (baseDuration + speed.durationDelta).coerceAtLeast(context.resources.getInteger(R.integer.config_folderDelay))
}

/** Get folder anim duration delta in milliseconds */
fun getFolderAnimDurationDelta(context: Context): Int {
    val prefs2 = PreferenceManager2.getInstance(context)
    return prefs2.folderAnimationSpeed.firstCached(prefs2).durationDelta
}

/** Apply Lawnchair custom allapps colour to the provided colour */
private fun getAllAppsBaseColor(context: Context, defaultColor: Int): Int {
    val prefs2 = PreferenceManager2.getInstance(context)
    val colorOptions: ColorOption = prefs2.appDrawerBackgroundColor.firstCached()
    val color = colorOptions.colorPreferenceEntry.lightColor.invoke(context)
    val baseColor = if (color != 0) color else defaultColor
    return ColorUtils.setAlphaComponent(baseColor, 255)
}

/** Apply Lawnchair custom allapps opacity and colour to the provided colour */
fun getAllAppsBackgroundColor(context: Context, defaultColor: Int): Int {
    val prefs = PreferenceManager.getInstance(context)
    val userOpacity = prefs.drawerOpacity.get()
    return ColorUtils.setAlphaComponent(getAllAppsBaseColor(context, defaultColor), (userOpacity * 255).roundToInt())
}

fun Context.checkPackagePermission(packageName: String, permissionName: String): Boolean {
    try {
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        info.requestedPermissions?.forEachIndexed { index, s ->
            if (s == permissionName) {
                return info.requestedPermissionsFlags?.get(index)?.hasFlag(REQUESTED_PERMISSION_GRANTED)!!
            }
        }
    } catch (_: PackageManager.NameNotFoundException) {
    }
    return false
}

fun ContentResolver.getDisplayName(uri: Uri): String? {
    query(uri, null, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return null
        val columnIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (columnIndex < 0) return null
        return cursor.getString(columnIndex)
    }
    return null
}

fun Bitmap.scaleDownToDisplaySize(context: Context, keepOriginal: Boolean = false): Bitmap {
    val originalSize = Size(width, height)
    return scaleDownTo(originalSize.scaleDownToDisplaySize(context), keepOriginal)
}

fun Bitmap.scaleDownTo(maxSize: Int, keepOriginal: Boolean = false): Bitmap {
    val originalSize = Size(width, height)
    return scaleDownTo(originalSize.scaleDownTo(maxSize), keepOriginal)
}

fun Bitmap.scaleDownTo(size: Size, keepOriginal: Boolean = false): Bitmap {
    if (size.width > width || size.height > height) return this

    val newBitmap = Bitmap.createScaledBitmap(this, size.width, size.height, true)
    if (newBitmap != this && !keepOriginal) {
        recycle()
    }
    return newBitmap
}

fun Size.scaleDownToDisplaySize(context: Context): Size {
    val metrics = context.resources.displayMetrics
    return scaleDownTo(max(metrics.widthPixels, metrics.heightPixels))
}

fun Size.scaleDownTo(maxSize: Int): Size {
    val width = width
    val height = height

    return when {
        width > height && width > maxSize -> {
            val newHeight = (height * maxSize.toFloat() / width).toInt()
            Size(maxSize, newHeight)
        }

        height > maxSize -> {
            val newWidth = (width * maxSize.toFloat() / height).toInt()
            Size(newWidth, maxSize)
        }

        else -> this
    }
}

fun bitmapToByteArray(bitmap: Bitmap): ByteArray {
    val stream = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
    return stream.toByteArray()
}

fun Context.isDefaultLauncher(): Boolean = getDefaultLauncherPackageName() == packageName

fun Context.getDefaultLauncherPackageName(): String? = runCatching { getDefaultResolveInfo()?.activityInfo?.packageName }.getOrNull()

fun Context.getDefaultResolveInfo(): ResolveInfo? {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
}

/**
 * Parses a version code into [Major, Minor, Stage, Release, Patch].
 * Handles both 8-digit (AA_BB_CC_DD) and 10-digit (AA_BB_CC_DD_EE) formats.
 *
 * Lawnchair format has: [Major, Minor, Stage, Release]
 *
 * pE format has: [Major, Minor, Stage, Release, Patch]
 */
private fun versionParser(version: Long): List<Int> {
    var ver = version

    // If version is less than 1 Billion (1,000,000,000), it is likely the 8-digit format
    // (AA_BB_CC_DD). Multiply by 100 to shift it to 10-digit format equivalent
    // (AA_BB_CC_DD_00), so the math below works for both.
    if (ver < 1_000_000_000L) {
        ver *= 100
    }

    val patch = (ver % 100).toInt() // EE
    val release = ((ver / 100) % 100).toInt() // DD
    val stage = ((ver / 10000) % 100).toInt() // CC
    val minor = ((ver / 1000000) % 100).toInt() // BB
    val major = ((ver / 100000000)).toInt() // AA

    return listOf(major, minor, stage, release, patch)
}

// pE-TODO: Make this actually sensible because the writing is really non-sense after re-reading for fourth time

/**
 * Get both current and APK version for the purpose of comparing them.
 * Returns a [Pair] of (current build version, apk build version) or null if parsing fails.
 */
fun Context.getApkVersionComparison(apkFile: File): Pair<List<Int>, List<Int>>? {
    val pm = packageManager

    val info = pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        ?: return null

    val apkVersionCode = if (Utilities.ATLEAST_P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }

    val currentVersionCode = if (Utilities.ATLEAST_P) {
        pm.getPackageInfo(packageName, 0).longVersionCode
    } else {
        BuildConfig.VERSION_CODE.toLong()
    }

    val apkParsed = versionParser(apkVersionCode)
    val currentParsed = versionParser(currentVersionCode)

    Log.d("UpdateCheck", "Current: $currentParsed, APK: $apkParsed")

    return Pair(currentParsed, apkParsed)
}

// pE-TODO: Make this actually sensible because the writing is really non-sense after re-reading for fourth time

/**
 * Get current version for the purpose of comparing them.
 * Returns a [Pair] of (current build version, apk build version else null)
 */
fun Context.getApkVersionComparison(): Pair<List<Int>, Nothing?> {
    val pm = packageManager

    val currentVersionCode = if (Utilities.ATLEAST_P) {
        pm.getPackageInfo(packageName, 0).longVersionCode
    } else {
        BuildConfig.VERSION_CODE.toLong()
    }

    val currentParsed = versionParser(currentVersionCode)

    Log.d("UpdateCheck", "Current: $currentParsed")

    return Pair(currentParsed, null)
}

fun Drawable.toBitmap(): Bitmap {
    if (this is BitmapDrawable) {
        return bitmap
    }

    val bitmap =
        createBitmap(intrinsicWidth.takeIf { it > 0 } ?: 1, intrinsicHeight.takeIf { it > 0 } ?: 1)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)

    return bitmap
}

fun createRoundedBitmap(color: Int, cornerRadius: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
    }
    val rect = RectF(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat())
    canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)
    return bitmap
}

fun getSignatureHash(context: Context, packageName: String): Long? {
    return try {
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }

        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners
        } else {
            packageInfo.signatures
        }
        signatures?.firstOrNull()?.hashCode()?.toLong()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

inline fun <T> listWhileNotNull(generator: () -> T?): List<T> = mutableListOf<T>().apply {
    while (true) {
        add(generator() ?: break)
    }
}

fun String.toTitleCase(): String = splitToSequence(" ")
    .map { word -> word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() } }
    .joinToString(" ")

/**
 * Calculate an `inSampleSize` as a power of 2 so that a decoded bitmap stays as small as possible
 * while both dimensions remain >= [reqWidth] / [reqHeight].
 */
fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    var inSampleSize = 1
    if (rawHeight > reqHeight || rawWidth > reqWidth) {
        val halfHeight = rawHeight / 2
        val halfWidth = rawWidth / 2
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    return inSampleSize
}

/**
 * Decode a bitmap from [path] downsampled to roughly [reqWidth] x [reqHeight] to avoid loading
 * full-resolution images into small views. Returns null if the file cannot be decoded.
 */
fun decodeSampledBitmapFromFile(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
    }
    return BitmapFactory.decodeFile(path, options)
}
