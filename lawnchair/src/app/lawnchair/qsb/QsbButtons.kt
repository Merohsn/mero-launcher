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
package app.lawnchair.qsb

import android.content.Context
import android.content.Intent

/**
 * Where the Gemini button on the dock search bar goes.
 *
 * The Gemini app is opened directly when it is installed. When it is not, the documented
 * assist action is used, which opens whatever assistant the device is set to. There is no
 * documented way to open a live Gemini conversation, so the button opens the app and stops there.
 */
object QsbButtons {

    private const val GEMINI_PACKAGE = "com.google.android.apps.bard"

    fun geminiIntent(context: Context): Intent? {
        val launch = context.packageManager.getLaunchIntentForPackage(GEMINI_PACKAGE)
        if (launch != null) {
            return launch.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
            )
        }
        val assist = Intent(Intent.ACTION_ASSIST)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return if (context.packageManager.resolveActivity(assist, 0) != null) assist else null
    }
}
