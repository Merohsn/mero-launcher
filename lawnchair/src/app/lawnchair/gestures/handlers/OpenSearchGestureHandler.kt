package app.lawnchair.gestures.handlers

import android.content.Context
import app.lawnchair.LawnchairLauncher
import app.lawnchair.openSearchPage
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.qsb.LawnQsbLayout

class OpenSearchGestureHandler(context: Context) : GestureHandler(context) {

    override suspend fun onTrigger(launcher: LawnchairLauncher) {
        val prefs = PreferenceManager2.getInstance(launcher)
        if (prefs.useLauncherSearchOnTap.firstCached()) {
            launcher.openSearchPage()
        } else {
            val searchProvider = LawnQsbLayout.getSearchProvider(launcher, prefs)
            searchProvider.launchSearchPage(launcher)
        }
    }
}
