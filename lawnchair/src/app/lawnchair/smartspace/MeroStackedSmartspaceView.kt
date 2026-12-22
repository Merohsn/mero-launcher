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
package app.lawnchair.smartspace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.Notification
import android.content.IntentFilter
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import app.lawnchair.smartspace.model.SmartspaceTarget
import com.android.launcher3.notification.NotificationListener
import com.android.launcher3.util.PackageUserKey
import com.android.launcher3.notification.NotificationKeyData
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.smartspace.provider.SmartspaceProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import com.android.launcher3.R
import com.android.launcher3.util.Themes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Mero Launcher: the At a Glance strip as stacked lines - the time, the day, then the weather.
 *
 * The weather line is whatever the existing smartspace source provides: the icon and the current
 * temperature, followed by any further text Google's own At a Glance widget draws (the city, the
 * high and the low), passed through unaltered. When that widget only draws a temperature, the line
 * is the temperature alone - this view never invents a city or a forecast.
 *
 * The lines share the height the strip is given: each one owns an equal box of it, so the type
 * grows with the height and the air between the lines grows with the type. The block can sit on
 * the left, in the middle or on the right, set in At a Glance settings.
 */
class MeroStackedSmartspaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    var previewMode: Boolean = false,
) : LinearLayout(context, attrs) {

    private val provider = SmartspaceProvider.INSTANCE.get(context)

    private val timeView = TextView(context)
    private val dayView = TextView(context)
    private val weatherText = TextView(context)
    private val weatherIcon = ImageView(context)
    private val weatherRow = LinearLayout(context)
    private val notificationView = TextView(context)
    private val appLabels = HashMap<String, String>()

    private val primaryColor = Themes.getAttrColor(context, android.R.attr.textColorPrimary)
    private val secondaryColor = Themes.getAttrColor(context, android.R.attr.textColorSecondary)

    private val timeFormatter = DateFormat.getTimeFormat(context)
    private val dayFormatter = SimpleDateFormat(
        DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEE d MMMM"),
        Locale.getDefault(),
    )

    private val clockTick = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = updateClock()
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false

        addView(buildLine(timeView, TIME_SIZE_SP, primaryColor, bold = true))
        addView(buildLine(dayView, DAY_SIZE_SP, secondaryColor, bold = false))
        addView(buildWeatherRow())
        addView(
            buildLine(notificationView, NOTIFICATION_SIZE_SP, secondaryColor, bold = false).apply {
                visibility = View.GONE
            },
        )
        applyAlignment()

        updateClock()
    }

    private fun buildLine(view: TextView, sizeSp: Float, color: Int, bold: Boolean): TextView {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        view.setTextColor(color)
        view.maxLines = 1
        view.ellipsize = android.text.TextUtils.TruncateAt.END
        view.includeFontPadding = false
        if (bold) {
            view.setTypeface(view.typeface, android.graphics.Typeface.BOLD)
        }
        view.gravity = Gravity.START
        return view
    }

    private fun buildWeatherRow(): LinearLayout {
        weatherRow.orientation = HORIZONTAL
        weatherRow.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        val iconSize = dp(ICON_SIZE_DP)
        weatherIcon.layoutParams = LayoutParams(iconSize, iconSize).apply {
            marginEnd = dp(4)
        }
        weatherIcon.visibility = View.GONE
        weatherText.setTextSize(TypedValue.COMPLEX_UNIT_SP, DAY_SIZE_SP)
        weatherText.setTextColor(secondaryColor)
        weatherText.maxLines = 1
        weatherText.ellipsize = android.text.TextUtils.TruncateAt.END
        weatherText.includeFontPadding = false
        weatherRow.addView(weatherIcon)
        weatherRow.addView(weatherText)
        return weatherRow
    }

    private val sizeSetting: Float
        get() = runCatching {
            PreferenceManager2.getInstance(context).smartspaceSizeFactor.firstCached()
        }.getOrDefault(1.2f)

    /**
     * How much of the height the block is allowed to use. The size setting is no longer a cap on
     * the text: the height the strip is given decides the scale, and this decides how much of that
     * height the text takes. The biggest step fills it, the smaller ones leave air.
     */
    private val fillFraction: Float
        get() = fillFractionFor(sizeSetting)

    /** How much bigger the clock line is than the rest of the block: a multiplier, not a scale. */
    private val clockScale: Float
        get() = runCatching {
            PreferenceManager2.getInstance(context).smartspaceClockScale.firstCached()
        }.getOrDefault(1f).coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE)

    private val alignmentSetting: Int
        get() = runCatching {
            PreferenceManager2.getInstance(context).smartspaceAlignment.firstCached()
        }.getOrDefault(ALIGN_START)

    /**
     * Where the block sits. Every line takes the full width of the cell, so each line's own
     * gravity is what moves it; the weather row moves as one piece, icon and text together.
     */
    private fun applyAlignment() {
        val gravity = when (alignmentSetting) {
            ALIGN_CENTER -> Gravity.CENTER_HORIZONTAL
            ALIGN_END -> Gravity.RIGHT
            else -> Gravity.LEFT
        }
        timeView.gravity = gravity or Gravity.CENTER_VERTICAL
        dayView.gravity = gravity or Gravity.CENTER_VERTICAL
        weatherText.gravity = gravity or Gravity.CENTER_VERTICAL
        notificationView.gravity = gravity or Gravity.CENTER_VERTICAL
        weatherRow.gravity = gravity or Gravity.CENTER_VERTICAL
    }

    /**
     * The block is drawn to the height it is given: every line owns an equal box of that height
     * and the text fills a fixed share of its own box. Nothing is left over to spread between the
     * lines, so a taller strip makes the type bigger, and the air around the type grows with the
     * type rather than with whatever height is spare.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = MeasureSpec.getSize(heightMeasureSpec)
        if (height > 0) {
            fillHeight(height)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun fillHeight(heightPx: Int) {
        val fill = fillFraction
        val clock = clockScale
        // Only the lines that are actually drawn take a box, so nothing is reserved for a line
        // that is not there.
        val base = 2 + if (weatherText.visibility == View.VISIBLE) 1 else 0
        var lines = base + if (notificationText.isNotBlank()) 1 else 0
        // The clock takes a box as many times taller as its own multiplier, and the other lines
        // share what is left. A bigger clock therefore brings the block scale down; it never
        // pushes another line out of the height.
        var unit = heightPx / (lines - 1 + clock)
        var sizePx = unit * BASE_FILL * fill
        // The notification line keeps its place only while its text stays readable. Below that it
        // gives its box back, and the remaining lines grow into the height instead.
        if (lines > base && sizePx < minTextPx()) {
            lines = base
            unit = heightPx / (lines - 1 + clock)
            sizePx = unit * BASE_FILL * fill
        }
        notificationAllowed = lines > base
        updateNotificationVisibility()

        setLineBox(timeView, (unit * clock).toInt())
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx * clock)
        setLineBox(dayView, unit.toInt())
        dayView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx * DAY_RATIO)
        setLineBox(weatherRow, unit.toInt())
        weatherText.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx * DAY_RATIO)
        setLineBox(notificationView, unit.toInt())
        notificationView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx * NOTIFICATION_RATIO)

        val icon = minOf(unit * ICON_BOX_SHARE, sizePx * DAY_RATIO).toInt()
        weatherIcon.layoutParams = weatherIcon.layoutParams.apply {
            width = icon
            height = icon
        }
    }

    /** Every line owns a box of the height it was given, so no space can pool between lines. */
    private fun setLineBox(view: View, box: Int) {
        val params = view.layoutParams as? LayoutParams ?: return
        if (params.height == box && params.topMargin == 0) return
        params.height = box
        params.topMargin = 0
        params.bottomMargin = 0
        view.layoutParams = params
    }

    private fun minTextPx(): Float = MIN_TEXT_SP * resources.displayMetrics.scaledDensity

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private var targetsJob: Job? = null
    private var notificationAllowed = true
    private var notificationText: String = ""

    /**
     * Reads the launcher's own notification listener - the one that already feeds the dots and
     * their counts - rather than listening for notifications a second time.
     */
    private val notificationsListener = object : NotificationListener.NotificationsChangedListener {
        override fun onNotificationPosted(
            postedPackageUserKey: PackageUserKey,
            notificationKey: NotificationKeyData,
        ) = refreshNotifications()

        override fun onNotificationRemoved(
            removedPackageUserKey: PackageUserKey,
            notificationKey: NotificationKeyData,
        ) = refreshNotifications()

        override fun onNotificationFullRefresh(activeNotifications: List<android.service.notification.StatusBarNotification>) =
            refreshNotifications()
    }

    private fun refreshNotifications() {
        val active = runCatching {
            NotificationListener.getInstanceIfConnected()?.activeNotifications?.toList()
        }.getOrNull().orEmpty()
        val newest = active
            .filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .maxByOrNull { it.postTime }
        if (newest == null) {
            notificationText = ""
            notificationView.text = null
            updateNotificationVisibility()
            return
        }
        val title = newest.notification.extras
            ?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?.takeIf { it.isNotBlank() }
        val app = appLabel(newest.packageName)
        val text = listOfNotNull(app, title).joinToString(NOTIFICATION_SEPARATOR)
        notificationText = text
        notificationView.text = text
        updateNotificationVisibility()
    }

    /** Shown only when there is something to say and the block has the room for a whole line. */
    private fun updateNotificationVisibility() {
        val visible = notificationAllowed && notificationText.isNotBlank()
        notificationView.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /**
     * True when a fragment is nothing but a date: weekday and month names in the current locale,
     * digits, and separators. A single name on its own is not enough, so a city called May or a
     * month-like word is left alone.
     */
    private fun isOnlyDate(fragment: String): Boolean {
        val locale = Locale.getDefault()
        val symbols = java.text.DateFormatSymbols.getInstance(locale)
        val names = (symbols.weekdays.asList() + symbols.shortWeekdays.asList() +
            symbols.months.asList() + symbols.shortMonths.asList())
            .filter { it.isNotBlank() }
            .map { it.lowercase(locale) }
            .sortedByDescending { it.length }
        var rest = fragment.lowercase(locale)
        var dateNames = 0
        for (name in names) {
            if (rest.contains(name)) {
                rest = rest.replace(name, " ")
                dateNames++
            }
        }
        val hasDigits = rest.any { it.isDigit() }
        rest = rest.filterNot { it.isDigit() || it.isWhitespace() || it in DATE_SEPARATORS }
        return rest.isEmpty() && (dateNames >= 2 || (dateNames >= 1 && hasDigits))
    }

    private fun appLabel(packageName: String): String? = appLabels.getOrPut(packageName) {
        runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault("")
    }.takeIf { it.isNotBlank() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateClock()
        runCatching {
            ContextCompat.registerReceiver(
                context,
                clockTick,
                IntentFilter(Intent.ACTION_TIME_TICK),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        NotificationListener.addNotificationsChangedListener(notificationsListener)
        refreshNotifications()
        if (targetsJob == null) {
            val targets = if (previewMode) provider.previewTargets else provider.targets
            targetsJob = targets
                .onEach(::onTargets)
                .launchIn(MainScope())
        }
    }

    override fun onDetachedFromWindow() {
        runCatching { context.unregisterReceiver(clockTick) }
        NotificationListener.removeNotificationsChangedListener(notificationsListener)
        targetsJob?.cancel()
        targetsJob = null
        super.onDetachedFromWindow()
    }

    private fun updateClock() {
        val now = Date()
        timeView.text = timeFormatter.format(now)
        dayView.text = dayFormatter.format(now)
    }

    private fun onTargets(targets: List<SmartspaceTarget>) {
        val weather = targets.firstOrNull {
            it.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER && it.headerAction != null
        }?.headerAction

        val icon = weather?.icon?.loadDrawable(context)
        weatherIcon.setImageDrawable(icon)
        weatherIcon.visibility = if (icon != null) View.VISIBLE else View.GONE

        // The temperature comes from the source as it is; the extra texts are whatever else that
        // widget drew, in the order it drew them. A fragment that only repeats the day line above
        // is dropped, so the date is not printed twice - but only while that line is shown, and
        // only when the fragment carries nothing but a date, so a city that reads like one stays.
        val dayShown = dayView.visibility == View.VISIBLE
        val extras = weather?.extras?.getStringArrayList(EXTRA_DETAILS).orEmpty()
            .filter { it.isNotBlank() }
            .filterNot { dayShown && isOnlyDate(it) }
        val parts = buildList {
            weather?.subtitle?.toString()?.takeIf { it.isNotBlank() }?.let(::add)
            addAll(extras)
        }
        weatherText.text = parts.joinToString(SEPARATOR)
        weatherText.visibility = if (parts.isEmpty() && icon == null) View.GONE else View.VISIBLE
    }

    companion object {
        /** Where the smartspace reader leaves the other texts Google's widget drew. */
        const val EXTRA_DETAILS = "mero_weather_details"

        private const val TIME_SIZE_SP = 14f
        private const val DAY_SIZE_SP = 11f
        private const val ICON_SIZE_DP = 14
        private const val NOTIFICATION_SIZE_SP = 10f
        private const val NOTIFICATION_SEPARATOR = " · "
        /** How much of its box the time line's text fills; the rest of the box is the air. */
        private const val BASE_FILL = 0.72f
        private const val DAY_RATIO = 0.79f
        private const val NOTIFICATION_RATIO = 0.71f
        private const val ICON_BOX_SHARE = 0.8f
        private const val MIN_TEXT_SP = 9f
        private const val MIN_CLOCK_SCALE = 1f
        private const val MAX_CLOCK_SCALE = 3f
        /** The size steps the setting offers, and how much of the height each one uses. */
        private val SIZE_STEPS = floatArrayOf(0.9f, 1.0f, 1.2f, 1.45f, 1.75f)
        private val FILL_FRACTIONS = floatArrayOf(0.6f, 0.72f, 0.85f, 0.93f, 1f)

        /**
         * The size setting read as a share of the height the strip is given: the biggest step
         * fills it, the smaller ones leave air. Both layouts read it here, so the setting means
         * the same thing whichever one is showing.
         */
        fun fillFractionFor(setting: Float): Float {
            var best = 0
            for (index in SIZE_STEPS.indices) {
                if (abs(setting - SIZE_STEPS[index]) < abs(setting - SIZE_STEPS[best])) best = index
            }
            return FILL_FRACTIONS[best]
        }
        private const val ALIGN_START = 0
        private const val ALIGN_CENTER = 1
        private const val ALIGN_END = 2
        private val DATE_SEPARATORS = charArrayOf(',', '.', '-', '/', ':', '|', '(', ')', '\u060C')
        private const val SEPARATOR = " · "
    }
}
