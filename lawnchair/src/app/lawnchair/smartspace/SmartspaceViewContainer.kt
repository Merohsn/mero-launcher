package app.lawnchair.smartspace

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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

    // Mero Launcher: the strip is resizable by dragging the handle in its corner.
    private var resizeHandle: View? = null
    private var resizing = false
    private var startRawX = 0f
    private var startRawY = 0f
    private var startColumns = 1
    private var startRows = 1

    init {
        // Mero Launcher: the optional stacked At a Glance - time, day, then the weather.
        val stacked = PreferenceManager2.getInstance(context).smartspaceStackedLayout.firstCached()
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
            (inflater.inflate(R.layout.smartspace_enhanced, this, false) as BcSmartspaceView).apply {
                this.previewMode = this@SmartspaceViewContainer.previewMode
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
