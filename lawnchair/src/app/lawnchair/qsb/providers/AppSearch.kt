package app.lawnchair.qsb.providers

import app.lawnchair.LawnchairLauncher
import app.lawnchair.openSearchPage
import app.lawnchair.qsb.ThemingMethod
import com.android.launcher3.Launcher
import com.android.launcher3.R

data object AppSearch : QsbSearchProvider(
    id = "app_search",
    name = R.string.search_provider_app_search,
    icon = R.drawable.ic_qsb_search,
    themingMethod = ThemingMethod.TINT,
    packageName = "",
    website = "",
    type = QsbSearchProviderType.LOCAL,
) {
    override suspend fun launch(launcher: Launcher, forceWebsite: Boolean) {
        // The field has to hold focus once the drawer is on screen, or it never shows the
        // keyboard and the suggestions.
        (launcher as? LawnchairLauncher)?.openSearchPage()
    }
}
