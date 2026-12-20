package app.lawnchair.ui.preferences.components.colorpreference

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.theme.color.ColorOption
import com.android.launcher3.R

/**
 * A background colour that carries a name, so the picker reads as "Midnight" rather than as a
 * hex value. The colours are chosen to work as app drawer and home background colours: ten dark
 * ones and six light ones, so both a dark and a light drawer have something to pick from.
 */
data class NamedColor(@StringRes val nameRes: Int, val color: Int)

val namedColors: List<NamedColor> = listOf(
    NamedColor(R.string.mero_color_midnight, 0xFF0F1222.toInt()),
    NamedColor(R.string.mero_color_graphite, 0xFF1B1B1F.toInt()),
    NamedColor(R.string.mero_color_deep_forest, 0xFF0E2318.toInt()),
    NamedColor(R.string.mero_color_deep_sea, 0xFF0A2233.toInt()),
    NamedColor(R.string.mero_color_plum, 0xFF2A0F2E.toInt()),
    NamedColor(R.string.mero_color_espresso, 0xFF241A12.toInt()),
    NamedColor(R.string.mero_color_slate, 0xFF3A4652.toInt()),
    NamedColor(R.string.mero_color_ocean, 0xFF14496B.toInt()),
    NamedColor(R.string.mero_color_moss, 0xFF2F4A2A.toInt()),
    NamedColor(R.string.mero_color_wine, 0xFF4A1E2B.toInt()),
    NamedColor(R.string.mero_color_cloud, 0xFFF4F4F7.toInt()),
    NamedColor(R.string.mero_color_linen, 0xFFFAF3E7.toInt()),
    NamedColor(R.string.mero_color_mint, 0xFFE6F5EC.toInt()),
    NamedColor(R.string.mero_color_sky, 0xFFE6F0FB.toInt()),
    NamedColor(R.string.mero_color_blush, 0xFFFBEAEF.toInt()),
    NamedColor(R.string.mero_color_sand, 0xFFF2EBDD.toInt()),
)

private val namedColorNames: Map<Int, Int> = namedColors.associate { it.color to it.nameRes }

/** The name of a palette colour, or null when the colour did not come from the palette. */
@Composable
fun namedColorLabel(color: Int): String? = namedColorNames[color]?.let { stringResource(id = it) }

/**
 * The label a colour entry shows. A name resource that cannot be read, or a palette entry that is
 * not there, leaves the entry reading "Custom" instead of taking the settings page down.
 */
@Composable
fun colorOptionLabel(color: Int): String {
    val resources = LocalContext.current.resources
    val nameRes = namedColorNames[color]
    if (nameRes != null) {
        runCatching { resources.getString(nameRes) }.getOrNull()?.let { return it }
    }
    return runCatching { resources.getString(R.string.custom) }.getOrNull() ?: "Custom"
}

val staticColors: List<ColorPreferenceEntry<ColorOption>> = (namedColors.asSequence()
    .map { ColorOption.CustomColor(it.color) } + sequenceOf(
    ColorOption.CustomColor(0xFFF32020),
    ColorOption.CustomColor(0xFFF20D69),
    ColorOption.CustomColor(0xFF7452FF),
    ColorOption.CustomColor(0xFF2C41C9),
    ColorOption.LawnchairBlue,
    ColorOption.CustomColor(0xFF00BAD6),
    ColorOption.CustomColor(0xFF00A399),
    ColorOption.CustomColor(0xFF47B84F),
    ColorOption.CustomColor(0xFFFFBB00),
    ColorOption.CustomColor(0xFFFF9800),
    ColorOption.CustomColor(0xFF7C5445),
    ColorOption.CustomColor(0xFF67818E),
)).map(ColorOption::colorPreferenceEntry).toList()

val dynamicColors: List<ColorPreferenceEntry<ColorOption>> =
    sequenceOf(ColorOption.SystemAccent, ColorOption.WallpaperPrimary)
        .filter(ColorOption::isSupported)
        .map(ColorOption::colorPreferenceEntry)
        .toList()

val dynamicColorsWithDefault: List<ColorPreferenceEntry<ColorOption>> =
    (dynamicColors.asSequence() + ColorOption.Default.colorPreferenceEntry).toList()
