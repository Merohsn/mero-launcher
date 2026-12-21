package app.lawnchair.gestures

import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.lifecycle.lifecycleScope
import app.lawnchair.LawnchairLauncher
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.preferences2.PreferenceManager2
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherState
import com.android.launcher3.Utilities
import com.android.launcher3.util.TouchController
import kotlin.math.abs
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Home screen swipe left and swipe right gestures, bound in Gestures settings.
 *
 * A horizontal swipe is taken over only when the workspace has no page left to scroll to in that
 * direction, so paging keeps working in both directions. Both gestures default to
 * [GestureHandlerConfig.NoOp], and while they are NoOp this controller never intercepts.
 */
class HorizontalSwipeTouchController(
    private val launcher: LawnchairLauncher,
    private val gestureController: GestureController,
) : TouchController {

    private val prefs = PreferenceManager2.getInstance(launcher)
    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop
    private val triggerDistance = touchSlop * 3f

    private var swipeLeftBound = false
    private var swipeRightBound = false

    private var noIntercept = false
    private var locked = false
    private var fired = false
    private var downOnPagedDock = false
    private var downX = 0f
    private var downY = 0f

    init {
        launcher.lifecycleScope.launch {
            prefs.swipeLeftGestureHandler.get()
                .onEach { swipeLeftBound = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
            prefs.swipeRightGestureHandler.get()
                .onEach { swipeRightBound = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
        }
    }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeLeftBound && !swipeRightBound) {
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetGesture()
                noIntercept = !canInterceptTouch(ev)
                if (noIntercept) {
                    return false
                }
                downOnPagedDock = isOnPagedDock(ev)
                downX = ev.x
                downY = ev.y
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (noIntercept || downOnPagedDock) {
                    return false
                }
                val diffX = ev.x - downX
                val diffY = ev.y - downY
                if (!locked) {
                    if (abs(diffX) <= touchSlop || abs(diffX) <= abs(diffY)) {
                        // Too short yet, or a vertical swipe: leave it to the other controllers.
                        return false
                    }
                    val swipingLeft = diffX < 0f
                    if (swipingLeft && !swipeLeftBound || !swipingLeft && !swipeRightBound) {
                        return false
                    }
                    if (canPageTowards(swipingLeft)) {
                        // The pager still has a page that way, so it keeps the gesture.
                        return false
                    }
                    locked = true
                }
                if (!fired && abs(diffX) >= triggerDistance) {
                    fired = true
                    if (diffX < 0f) {
                        gestureController.onSwipeLeft()
                    } else {
                        gestureController.onSwipeRight()
                    }
                }
                return true
            }
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            resetGesture()
        }
        return true
    }

    private fun resetGesture() {
        locked = false
        fired = false
    }

    private fun canInterceptTouch(ev: MotionEvent): Boolean {
        if ((ev.edgeFlags and Utilities.EDGE_NAV_BAR) != 0) {
            return false
        }
        // An icon with its own horizontal swipe gesture keeps that gesture.
        val isIconSwipe = launcher.workspace?.let {
            val coord = floatArrayOf(ev.x, ev.y)
            launcher.dragLayer.mapCoordInSelfToDescendant(it, coord)
            it.isTouchOnIconWithSwipeGesture(coord[0], coord[1], false)
        } ?: false
        if (isIconSwipe || launcher.hotseat?.isTouchOnIconWithSwipeGesture(ev.x, ev.y, false) == true) {
            return false
        }
        return AbstractFloatingView.getTopOpenView(launcher) == null &&
            launcher.isInState(LauncherState.NORMAL)
    }

    private fun isOnPagedDock(ev: MotionEvent): Boolean {
        val hotseat = launcher.hotseat ?: return false
        return hotseat.pagedView.isPagingEnabled && launcher.dragLayer.isEventOverView(hotseat, ev)
    }

    /**
     * Whether the workspace can still scroll a page in the direction the finger is moving, which
     * is what decides if the swipe belongs to the pager or to the gesture.
     */
    private fun canPageTowards(swipingLeft: Boolean): Boolean {
        val workspace = launcher.workspace ?: return false
        val pageCount = workspace.pageCount
        if (pageCount <= 1) {
            return false
        }
        val currentPage = workspace.currentPage
        val rtl = Utilities.isRtl(launcher.resources)
        // A left swipe goes to the next page in LTR and to the previous one in RTL.
        return if (swipingLeft != rtl) currentPage < pageCount - 1 else currentPage > 0
    }
}
