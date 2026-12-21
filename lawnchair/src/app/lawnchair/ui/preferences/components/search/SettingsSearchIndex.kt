package app.lawnchair.ui.preferences.components.search

import androidx.annotation.StringRes
import app.lawnchair.ui.preferences.navigation.About
import app.lawnchair.ui.preferences.navigation.AppDrawer
import app.lawnchair.ui.preferences.navigation.Dock
import app.lawnchair.ui.preferences.navigation.Folders
import app.lawnchair.ui.preferences.navigation.General
import app.lawnchair.ui.preferences.navigation.HomeScreen
import app.lawnchair.ui.preferences.navigation.HomeScreenGrid
import app.lawnchair.ui.preferences.navigation.PreferenceRoute
import app.lawnchair.ui.preferences.navigation.Quickstep
import app.lawnchair.ui.preferences.navigation.Smartspace
import com.android.launcher3.R

/** One searchable setting: what it is called, which screen it lives on, and where to go. */
data class SettingsSearchEntry(
    @StringRes val titleRes: Int,
    @StringRes val screenRes: Int,
    val route: PreferenceRoute,
)

/**
 * The index behind Settings search. Every entry points at a real destination, so tapping a result
 * always lands on the screen that holds the setting.
 */
val settingsSearchIndex: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(R.string.columns, R.string.home_screen_grid, HomeScreenGrid),
    SettingsSearchEntry(R.string.rows, R.string.home_screen_grid, HomeScreenGrid),
    SettingsSearchEntry(R.string.dock_icons, R.string.home_screen_grid, HomeScreenGrid),
    SettingsSearchEntry(R.string.icon_sizes, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.label_size, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.widget_unlimited_size_label, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.force_widget_resize_label, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.force_rounded_widgets, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.allow_widget_overlap, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.widget_padding_label, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.app_drawer_columns, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.row_height_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.app_drawer_indent_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.top_padding_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.drawer_sections_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.drawer_letter_rail_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.drawer_text_color_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.icon_sizes, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.label_size, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.general_label, R.string.general_label, General),
    SettingsSearchEntry(R.string.home_screen_label, R.string.home_screen_label, HomeScreen),
    SettingsSearchEntry(R.string.home_screen_grid, R.string.home_screen_label, HomeScreenGrid),
    SettingsSearchEntry(R.string.dock_label, R.string.dock_label, Dock),
    SettingsSearchEntry(R.string.app_drawer_label, R.string.app_drawer_label, AppDrawer),
    SettingsSearchEntry(R.string.folders_label, R.string.folders_label, Folders),
    SettingsSearchEntry(R.string.quickstep_label, R.string.quickstep_label, Quickstep),
    SettingsSearchEntry(R.string.smartspace_widget, R.string.smartspace_widget, Smartspace),
    SettingsSearchEntry(R.string.about_label, R.string.about_label, About),
)
