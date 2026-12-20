/*
 * Copyright 2021, Lawnchair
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

package app.lawnchair.ui.preferences.components

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.lifecycle.Lifecycle
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.util.lifecycleState
import com.android.launcher3.R
import com.android.launcher3.notification.NotificationListener
import com.android.launcher3.settings.SettingsActivity.EXTRA_FRAGMENT_ARGS
import com.android.launcher3.settings.SettingsActivity.EXTRA_FRAGMENT_HIGHLIGHT_KEY
import com.android.launcher3.util.MSDLPlayerWrapper
import com.android.launcher3.util.SettingsCache
import com.android.launcher3.util.SettingsCache.NOTIFICATION_BADGING_URI
import com.google.android.msdl.data.model.MSDLToken
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

@Composable
fun NotificationDotsPreference(
    enabled: Boolean,
    serviceEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showOpenSettingsDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val showWarning = enabled && !serviceEnabled
    val summary = when {
        showWarning -> R.string.missing_notification_access_label
        enabled -> R.string.notification_dots_desc_on
        else -> R.string.notification_dots_desc_off
    }
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(context)

    PreferenceTemplate(
        title = { Text(text = stringResource(id = R.string.notification_dots)) },
        modifier = modifier,
        description = { Text(text = stringResource(id = summary)) },
        endWidget = if (showWarning) {
            {
                Icon(
                    modifier = Modifier
                        .padding(8.dp)
                        .size(24.dp),
                    painter = painterResource(id = R.drawable.ic_warning),
                    contentDescription = "",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            null
        },
        onClick = {
            if (showWarning) {
                runCatching { mMSDLPlayerWrapper.playToken(MSDLToken.FAILURE) }
                showPermissionDialog = true
            } else {
                runCatching { mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS) }
                // This row leaves the launcher for the phone's own notification settings, so it
                // says so first instead of dropping him out of the page he was reading.
                showOpenSettingsDialog = true
            }
        },
    )

    if (showOpenSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showOpenSettingsDialog = false },
            title = { Text(text = stringResource(id = R.string.notification_dots_open_settings_title)) },
            text = { Text(text = stringResource(id = R.string.notification_dots_open_settings_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOpenSettingsDialog = false
                        val extras = bundleOf(EXTRA_FRAGMENT_HIGHLIGHT_KEY to "notification_badging")
                        startFirstAvailable(
                            context,
                            Intent("android.settings.NOTIFICATION_SETTINGS")
                                .putExtra(EXTRA_FRAGMENT_ARGS, extras),
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                            Intent(Settings.ACTION_SETTINGS),
                        )
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(id = R.string.notification_dots_open_settings_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showOpenSettingsDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (showPermissionDialog) {
        NotificationAccessConfirmation {
            showPermissionDialog = false
        }
    }
}

@Composable
fun NotificationAccessConfirmation(
    modifier: Modifier = Modifier,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val appName = stringResource(id = R.string.derived_app_name)

    PermissionDialog(
        title = stringResource(id = R.string.missing_notification_access_label),
        modifier = modifier,
        text = stringResource(id = R.string.missing_notification_access_desc, appName),
        isPermanentlyDenied = true,
        onConfirm = {},
        onDismiss = onDismissRequest,
        onGoToSettings = {
            onDismissRequest()

            val cn = ComponentName(context, NotificationListener::class.java)
            val showFragmentArgs = Bundle()
            showFragmentArgs.putString(
                EXTRA_FRAGMENT_HIGHLIGHT_KEY,
                cn.flattenToString(),
            )

            startFirstAvailable(
                context,
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_FRAGMENT_HIGHLIGHT_KEY, cn.flattenToString())
                    .putExtra(EXTRA_FRAGMENT_ARGS, showFragmentArgs),
                Intent(Settings.ACTION_SETTINGS),
            )
        },
    )
}

fun notificationDotsEnabled(context: Context) = callbackFlow {
    val observer = SettingsCache.OnChangeListener {
        val enabled = runCatching {
            SettingsCache.INSTANCE.get(context).getValue(NOTIFICATION_BADGING_URI)
        }.getOrDefault(false)
        trySend(enabled)
    }
    val settingsCache = runCatching { SettingsCache.INSTANCE.get(context) }.getOrNull()
    if (settingsCache == null) {
        // Without the settings cache the page still has to open, so report the dots as off.
        trySend(false)
        awaitClose { }
        return@callbackFlow
    }
    observer.onSettingsChanged(false)
    runCatching { settingsCache.register(NOTIFICATION_BADGING_URI, observer) }
    awaitClose { runCatching { settingsCache.unregister(NOTIFICATION_BADGING_URI, observer) } }
}

/**
 * Opens the first of [intents] the device can actually handle.
 *
 * Some builds ship a notification settings activity that refuses the deep-link extras the
 * launcher passes, and a device without notification-listener settings has none at all. Either
 * way the preference must not close the app, so a screen that cannot be opened falls through to
 * the next one, and the last resort is the top-level settings screen.
 */
private fun startFirstAvailable(context: Context, vararg intents: Intent) {
    for (intent in intents) {
        val opened = runCatching {
            // From an activity the settings screen opens into the launcher's own task, so coming
            // back lands on the page he left instead of the start of the settings app.
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
        if (opened) return
    }
}

fun isNotificationServiceEnabled(context: Context): Boolean = try {
    val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners",
    )
    val myListener = ComponentName(context, NotificationListener::class.java)
    enabledListeners != null &&
        (
            enabledListeners.contains(myListener.flattenToString()) ||
                enabledListeners.contains(myListener.flattenToShortString())
            )
} catch (_: RuntimeException) {
    // A device that refuses the read must show the page as "access off", not close the app.
    false
}

@Composable
fun notificationServiceEnabled(): Boolean {
    val context = LocalContext.current

    val enabledState = remember { mutableStateOf(isNotificationServiceEnabled(context)) }
    val resumed = lifecycleState().isAtLeast(Lifecycle.State.RESUMED)

    if (resumed) {
        DisposableEffect(null) {
            enabledState.value = isNotificationServiceEnabled(context)
            onDispose { }
        }
    }

    return enabledState.value
}
