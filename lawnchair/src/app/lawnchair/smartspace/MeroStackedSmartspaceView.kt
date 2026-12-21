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
import app.lawnchair.smartspace.provider.SmartspaceProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import com.android.launcher3.R
import com.android.launcher3.util.Themes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Mero Launcher: the At a Glance strip as three stacked lines - the time, the day, then the weather.
 *
 * The weather line is whatever the existing smartspace source provides: the icon and the current
 * temperature, followed by any further text Google's own At a Glance widget draws (the city, the
 * high and the low), passed through unaltered. When that widget only draws a temperature, the line
 * is the temperature alone - this view never invents a city or a forecast.
 *
 * The type sizes are chosen for the cell the strip lives in rather than for the whole screen: three
 * lines of 14sp and 11sp come to about 43dp, which leaves room inside a 68dp cell.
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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private var targetsJob: Job? = null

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
            notificationView.visibility = View.GONE
            notificationView.text = null
            return
        }
        val title = newest.notification.extras
            ?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?.takeIf { it.isNotBlank() }
        val app = appLabel(newest.packageName)
        val text = listOfNotNull(app, title).joinToString(NOTIFICATION_SEPARATOR)
        if (text.isBlank()) {
            notificationView.visibility = View.GONE
        } else {
            notificationView.text = text
            notificationView.visibility = View.VISIBLE
        }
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
        // widget drew, in the order it drew them.
        val parts = buildList {
            weather?.subtitle?.toString()?.takeIf { it.isNotBlank() }?.let(::add)
            weather?.extras?.getStringArrayList(EXTRA_DETAILS)?.filter { it.isNotBlank() }?.let(::addAll)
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
        private const val SEPARATOR = " · "
    }
}
