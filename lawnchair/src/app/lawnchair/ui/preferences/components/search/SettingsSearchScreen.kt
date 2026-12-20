package app.lawnchair.ui.preferences.components.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupItem
import app.lawnchair.ui.preferences.components.layout.PreferenceSearchScaffold
import app.lawnchair.ui.preferences.navigation.PreferenceRoute
import com.android.launcher3.R

/** Settings search: type part of a setting's name and jump to the screen that holds it. */
@Composable
fun SettingsSearchScreen(
    onNavigate: (PreferenceRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }

    PreferenceSearchScaffold(
        value = query,
        onValueChange = { query = it },
        modifier = modifier,
        placeholder = { Text(text = stringResource(R.string.settings_search_hint)) },
    ) { padding ->
        val results = remember(query) {
            if (query.isBlank()) {
                settingsSearchIndex
            } else {
                settingsSearchIndex.filter { entry ->
                    context.getString(entry.titleRes).contains(query, ignoreCase = true) ||
                        context.getString(entry.screenRes).contains(query, ignoreCase = true)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding,
        ) {
            if (results.isEmpty()) {
                item {
                    PreferenceGroupItem(cutTop = false, cutBottom = false) {
                        Text(text = stringResource(R.string.settings_search_no_results))
                    }
                }
            }
            items(results) { entry ->
                PreferenceGroupItem(cutTop = false, cutBottom = false) {
                    ClickablePreference(
                        label = context.getString(entry.titleRes),
                        subtitle = context.getString(entry.screenRes),
                        onClick = { onNavigate(entry.route) },
                    )
                }
            }
        }
    }
}
