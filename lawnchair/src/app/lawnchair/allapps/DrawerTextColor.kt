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
package app.lawnchair.allapps

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import com.android.launcher3.R

/** Colour of every piece of text in the app drawer. */
enum class DrawerTextColor(@StringRes val labelResourceId: Int) {
    /** Chosen from what is behind the drawer. */
    AUTO(R.string.drawer_text_color_auto),

    /** Near-black text whatever the background. */
    DARK(R.string.drawer_text_color_dark),

    /** White text whatever the background. */
    LIGHT(R.string.drawer_text_color_light),
    ;

    companion object {
        fun values() = listOf(AUTO, DARK, LIGHT)

        fun fromString(string: String) = values()
            .firstOrNull { it.name.equals(string, ignoreCase = true) } ?: AUTO

        fun entries(): List<ListPreferenceEntry<DrawerTextColor>> = values().map {
            ListPreferenceEntry(value = it) { stringResource(id = it.labelResourceId) }
        }
    }
}
