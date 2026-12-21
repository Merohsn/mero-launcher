package app.lawnchair

import com.android.app.animation.Interpolators
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.anim.AnimatorListeners.forEndCallback
import com.android.launcher3.states.StateAnimationConfig
import com.android.launcher3.touch.AllAppsSwipeController
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

suspend fun Launcher.animateToAllApps() {
    suspendCancellableCoroutine { cont ->
        val duration = LauncherState.ALL_APPS.getTransitionDuration(this, true).toLong()
        val config = StateAnimationConfig()
        AllAppsSwipeController.applyNormalToAllAppsAnimConfig(this, config)
        config.duration = duration

        val animation = stateManager
            .createAnimationToNewWorkspace(LauncherState.ALL_APPS, config)
        val anim = animation.animationPlayer
        anim.setFloatValues(0f, 1f)
        anim.duration = duration
        anim.interpolator = Interpolators.DECELERATE
        anim.addListener(forEndCallback(Runnable { cont.resume(Unit) }))
        animation.dispatchOnStart()
        anim.start()
        cont.invokeOnCancellation { anim.cancel() }
    }
}

/**
 * Opens Mero Launcher's own search page: the app drawer with the search field focused.
 *
 * The dock search bar and the Search gesture use this by default, so a tap lands on the
 * launcher's own search instead of handing off to the search app.
 */
suspend fun LawnchairLauncher.openSearchPage() {
    val searchUiManager = appsView.searchUiManager
    searchUiManager.setDirectFocus(true)
    animateToAllApps()
    // The drawer's search field only shows the zero state and the keyboard once it holds focus,
    // so focus it after the drawer is on screen rather than before.
    searchUiManager.editText?.let {
        it.requestFocus()
        it.showKeyboard()
    }
}
