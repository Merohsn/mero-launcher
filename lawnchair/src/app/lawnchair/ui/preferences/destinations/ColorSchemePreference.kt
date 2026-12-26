/*
 * Copyright (C) 2026 Mero Launcher
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.components.colorpreference.colorSchemes
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import com.android.launcher3.R

/** The section headings, which are the families the schemes were written in. */
private val familyLabelsAr = mapOf(
    "Blue" to "أزرق",
    "Green" to "أخضر",
    "Hot" to "حار",
    "Neutral" to "محايد",
    "Pink" to "وردي",
    "Purple" to "بنفسجي",
    "Warm" to "دافئ",
)

/**
 * The colour scheme picker. Choosing a scheme takes the accent over from the accent picker; choosing
 * "None" puts the launcher back to colouring itself from the accent, exactly as it did before.
 */
@Composable
fun ColorSchemePreference() {
    val adapter = preferenceManager2().colorScheme.getAdapter()
    val selected by adapter.state
    val isArabic = LocalConfiguration.current.locales[0].language == "ar"
    PreferenceLayout(label = stringResource(id = R.string.mero_color_scheme)) {
        PreferenceGroup {
            SchemeRow(
                label = stringResource(id = R.string.mero_color_scheme_none),
                start = MaterialTheme.colorScheme.primary,
                middle = MaterialTheme.colorScheme.primary,
                end = MaterialTheme.colorScheme.primaryContainer,
                selected = selected.isEmpty(),
                onClick = { adapter.onChange("") },
            )
        }
        colorSchemes.groupBy { it.family }.forEach { (family, schemes) ->
            PreferenceGroup(heading = if (isArabic) familyLabelsAr[family] ?: family else family) {
                schemes.forEach { scheme ->
                    SchemeRow(
                        label = if (isArabic) scheme.labelAr else scheme.labelEn,
                        start = scheme.gradientStart,
                        middle = scheme.accent,
                        end = scheme.gradientEnd,
                        selected = selected == scheme.key,
                        onClick = { adapter.onChange(scheme.key) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SchemeRow(
    label: String,
    start: Color,
    middle: Color,
    end: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(start, middle, end))),
        )
        Text(
            text = label,
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        RadioButton(selected = selected, onClick = onClick)
    }
}
