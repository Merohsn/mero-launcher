package app.lawnchair.smartspace

import android.content.Context
import android.app.Notification
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.launcher
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.navigation.Smartspace
import com.android.launcher3.CellLayout
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.CheckLongPressHelper
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.R
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.notification.NotificationKeyData
import com.android.launcher3.notification.NotificationListener
import com.android.launcher3.util.PackageUserKey
import com.android.launcher3.util.Themes
import com.android.launcher3.views.OptionsPopupView
import com.patrykmichalik.opto.core.setBlocking
import kotlin.math.roundToInt

class SmartspaceViewContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val previewMode: Boolean = false,
) : FrameLayout(context, attrs) {

    private val longPressHelper = CheckLongPressHelper(this) { performLongClick() }
    private val smartspaceView: View

    // Mero Launcher: the At a Glance layout this strip is built with.
    private val stacked: Boolean = PreferenceManager2.getInstance(context).smartspaceStackedLayout.firstCached()

    // Mero Launcher: the strip is resizable by dragging the handle in its corner.
    private var resizeHandle: View? = null
    private var resizing = false
    private var startRawX = 0f
    private var startRawY = 0f
    private var startColumns = 1
    private var startRows = 1

    // Mero Launcher: the notification line under the single-line layout.
    private var notificationLine: TextView? = null
    private var notificationText: String = ""
    private val appLabels = HashMap<String, String>()

    init {
        // Mero Launcher: the At a Glance layout is a choice - the stacked block, or the single
        // line. Both carry the notification line; the stacked block draws its own.
        smartspaceView = if (stacked) {
            MeroStackedSmartspaceView(context).apply {
                previewMode = this@SmartspaceViewContainer.previewMode
                // Fills the cell so a taller cell reaches the text sizing.
                layoutParams = FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.MATCH_PARENT,
                )
                gravity = Gravity.CENTER_VERTICAL
            }
        } else {
            val inflater = LayoutInflater.from(context)
            val card = (inflater.inflate(R.layout.smartspace_enhanced, this, false) as BcSmartspaceView).apply {
                this.previewMode = this@SmartspaceViewContainer.previewMode
            }
            val line = buildNotificationLine()
            notificationLine = line
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.MATCH_PARENT,
                )
                addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(line, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        }
        val dp = InvariantDeviceProfile.INSTANCE.get(context).getDeviceProfile(context)
        val leftPadding = dp.widgetPadding.left
        val rightPadding = dp.widgetPadding.right
        smartspaceView.setPadding(leftPadding, top, rightPadding, bottom)
        setOnLongClickListener {
            openOptions()
            true
        }
        addView(smartspaceView)
        if (!previewMode) {
            addResizeHandle()
        }
    }

    /**
     * True while the strip has a horizontal gesture of its own: the single-line card swipes
     * between its own cards. The stacked block has nothing to swipe, so a horizontal drag over it
     * belongs to the workspace and must still page it.
     */
    fun usesHorizontalGestures(): Boolean = !stacked

    private fun openOptions() {
        if (previewMode) return

        val launcher = context.launcher
        val pos = Rect()
        launcher.dragLayer.getDescendantRectRelativeToSelf(smartspaceView, pos)
        OptionsPopupView.show<LawnchairLauncher>(
            launcher,
            RectF(pos),
            listOf(getResizeOption(), getCustomizeOption()),
            true,
        )
    }

    private fun getResizeOption() = OptionsPopupView.OptionItem(
        context,
        R.string.smartspace_resize_action,
        R.drawable.widgets_24px,
        StatsLogManager.LauncherEvent.IGNORE,
    ) {
        startResizing()
        true
    }

    private fun getCustomizeOption() = OptionsPopupView.OptionItem(
        context,
        R.string.action_customize,
        R.drawable.ic_setting,
        StatsLogManager.LauncherEvent.IGNORE,
    ) {
        context.startActivity(PreferenceActivity.createIntent(context, Smartspace))
        true
    }

    // ---------------------------------------------------------------------------------------
    // Mero Launcher: free resizing. The handle is only there while the item is in resize mode,
    // which the long press menu opens, so it never takes touch from the strip or the workspace.
    // ---------------------------------------------------------------------------------------

    private fun addResizeHandle() {
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Themes.getAttrColor(context, android.R.attr.colorAccent))
            }
            alpha = 0.9f
            visibility = View.GONE
            contentDescription = context.getString(R.string.smartspace_resize_handle)
            setOnTouchListener { view, event -> onHandleTouch(view, event) }
        }
        addView(
            handle,
            LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(6), dp(6))
            },
        )
        resizeHandle = handle
    }

    private fun startResizing() {
        if (previewMode || resizing) return
        resizing = true
        resizeHandle?.visibility = View.VISIBLE
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setStroke(dp(2), Themes.getAttrColor(context, android.R.attr.colorAccent))
        }
    }

    private fun stopResizing() {
        resizing = false
        resizeHandle?.visibility = View.GONE
        background = null
    }

    private fun onHandleTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                startRawX = event.rawX
                startRawY = event.rawY
                val lp = layoutParams as? CellLayoutLayoutParams
                startColumns = lp?.cellHSpan ?: 1
                startRows = lp?.cellVSpan ?: 1
                view.isPressed = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                resizeTo(event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                view.isPressed = false
                saveSpan()
                stopResizing()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                view.isPressed = false
                stopResizing()
                return true
            }
        }
        return false
    }

    /** One cell of drag is one cell of size, in both directions, inside the grid's limits. */
    private fun resizeTo(rawX: Float, rawY: Float) {
        val lp = layoutParams as? CellLayoutLayoutParams ?: return
        val profile = InvariantDeviceProfile.INSTANCE.get(context).getDeviceProfile(context)
        val cellWidth = profile.cellWidthPx.coerceAtLeast(1)
        val cellHeight = profile.cellHeightPx.coerceAtLeast(1)
        val columns = (startColumns + ((rawX - startRawX) / cellWidth).roundToInt())
            .coerceIn(1, profile.inv.numColumns)
        val rows = (startRows + ((rawY - startRawY) / cellHeight).roundToInt())
            .coerceIn(1, profile.inv.numRows)
        if (columns == lp.cellHSpan && rows == lp.cellVSpan) return

        val cellLayout = cellLayoutOf(this)
        cellLayout?.markCellsAsUnoccupiedForView(this)
        lp.cellHSpan = columns
        lp.cellVSpan = rows
        cellLayout?.markCellsAsOccupiedForView(this)
        (parent as? View)?.requestLayout()
        cellLayout?.requestLayout()
    }

    /** The workspace item sits in the cell layout's own child container, so walk up to find it. */
    private fun cellLayoutOf(view: View): CellLayout? {
        var parent = view.parent
        while (parent is ViewGroup) {
            if (parent is CellLayout) return parent
            parent = parent.parent
        }
        return null
    }

    private fun saveSpan() {
        val lp = layoutParams as? CellLayoutLayoutParams ?: return
        val prefs = PreferenceManager2.getInstance(context)
        if (prefs.smartspaceRowSpan.firstCached() != lp.cellVSpan) {
            prefs.smartspaceRowSpan.setBlocking(lp.cellVSpan)
        }
        if (prefs.smartspaceColumnSpan.firstCached() != lp.cellHSpan) {
            prefs.smartspaceColumnSpan.setBlocking(lp.cellHSpan)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------------------------------
    // Mero Launcher: the notification line, shown under the single-line layout as well.
    // ---------------------------------------------------------------------------------------

    private fun buildNotificationLine(): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, NOTIFICATION_SIZE_SP)
        setTextColor(Themes.getAttrColor(context, android.R.attr.textColorSecondary))
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        includeFontPadding = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(0, dp(2), 0, 0)
        visibility = View.GONE
    }

    private val notificationsListener = object : NotificationListener.NotificationsChangedListener {
        override fun onNotificationPosted(
            postedPackageUserKey: PackageUserKey,
            notificationKey: NotificationKeyData,
        ) = refreshNotification()

        override fun onNotificationRemoved(
            removedPackageUserKey: PackageUserKey,
            notificationKey: NotificationKeyData,
        ) = refreshNotification()

        override fun onNotificationFullRefresh(activeNotifications: List<android.service.notification.StatusBarNotification>) =
            refreshNotification()
    }

    /** The newest notification, worded the same way the stacked block words it. */
    private fun refreshNotification() {
        val line = notificationLine ?: return
        val active = runCatching {
            NotificationListener.getInstanceIfConnected()?.activeNotifications?.toList()
        }.getOrNull().orEmpty()
        val newest = active
            .filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .maxByOrNull { it.postTime }
        val title = newest?.notification?.extras
            ?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?.takeIf { it.isNotBlank() }
        val app = newest?.packageName?.let { appLabel(it) }
        notificationText = listOfNotNull(app, title).joinToString(NOTIFICATION_SEPARATOR)
        line.text = notificationText
        requestLayout()
    }

    private fun appLabel(packageName: String): String? = appLabels.getOrPut(packageName) {
        runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault("")
    }.takeIf { it.isNotBlank() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (notificationLine != null) {
            NotificationListener.addNotificationsChangedListener(notificationsListener)
            refreshNotification()
        }
    }

    override fun onDetachedFromWindow() {
        if (notificationLine != null) {
            NotificationListener.removeNotificationsChangedListener(notificationsListener)
        }
        super.onDetachedFromWindow()
    }

    /**
     * The line keeps its place only while it stays readable; below that it goes and the card
     * above it takes the height, so nothing is drawn that the cell cannot hold.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val line = notificationLine
        if (line != null) {
            val height = MeasureSpec.getSize(heightMeasureSpec)
            val fill = MeroStackedSmartspaceView.fillFractionFor(
                PreferenceManager2.getInstance(context).smartspaceSizeFactor.firstCached(),
            )
            val sizePx = (height / LINES_WITH_NOTIFICATION) * NOTIFICATION_FILL * fill
            if (height <= 0 || sizePx < minNotificationPx() || notificationText.isBlank()) {
                line.visibility = View.GONE
            } else {
                line.visibility = View.VISIBLE
                line.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun minNotificationPx(): Float = MIN_NOTIFICATION_SP * resources.displayMetrics.scaledDensity

    companion object {
        private const val NOTIFICATION_SIZE_SP = 12f
        private const val NOTIFICATION_SEPARATOR = " · "
        private const val NOTIFICATION_FILL = 0.72f
        private const val LINES_WITH_NOTIFICATION = 5f
        private const val MIN_NOTIFICATION_SP = 9f
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (resizing) return false
        longPressHelper.onTouchEvent(ev)
        return longPressHelper.hasPerformedLongPress()
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        longPressHelper.onTouchEvent(ev)
        return true
    }

    override fun cancelLongPress() {
        super.cancelLongPress()
        longPressHelper.cancelLongPress()
    }
}
