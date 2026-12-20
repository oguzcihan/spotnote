package com.spotnote.ui.components

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

/** An installed app that offers an action on selected text (dictionary, translator, assistant, browser…). */
data class TextApp(
    val label: String,
    val component: ComponentName,
    val icon: ImageBitmap?,
)

/**
 * Apps answering ACTION_PROCESS_TEXT, as Android's own text selection menu lists them. Needs the matching
 * `<queries>` entry in the manifest to see them.
 */
fun Context.processTextApps(): List<TextApp> {
    val iconPx = (resources.displayMetrics.density * ICON_DP).toInt()
    return packageManager.queryIntentActivities(processTextIntent(), 0)
        .filter { it.activityInfo.packageName != packageName && it.activityInfo.exported }
        .map { info ->
            TextApp(
                label = info.loadLabel(packageManager).toString(),
                component = ComponentName(info.activityInfo.packageName, info.activityInfo.name),
                icon = runCatching { info.loadIcon(packageManager).toBitmap(iconPx, iconPx).asImageBitmap() }.getOrNull(),
            )
        }
        .distinctBy { it.component }
        .sortedBy { it.label.lowercase() }
}

/** Hands [text] to [app] read-only: the selection lives in a PDF, so a replacement could not be applied. */
fun Context.launchTextApp(app: TextApp, text: String): Boolean = try {
    startActivity(
        processTextIntent()
            .setComponent(app.component)
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private fun processTextIntent() = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")

private const val ICON_DP = 24
