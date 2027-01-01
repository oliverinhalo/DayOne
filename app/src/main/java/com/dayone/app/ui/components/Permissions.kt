package com.dayone.app.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

/** The app's own page in system Settings, which is the only way back from a permanent "no". */
fun Context.openAppSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:$packageName"))
        )
    }
}

/** Android's notification switches for this app, including the sound and vibration of reminders. */
fun Context.openNotificationSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }.onFailure { openAppSettings() }
}

/**
 * Asks for a permission, and falls back to system Settings once Android has stopped
 * showing the prompt - after two refusals it denies silently, and a button that only ever
 * re-asks looks broken.
 */
@Composable
fun rememberPermissionRequest(permission: String, onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    var couldExplainBefore by remember { mutableStateOf(false) }
    fun canExplain() = context.findActivity()
        ?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, permission) } ?: false

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onResult(granted)
        if (!granted && !couldExplainBefore && !canExplain()) context.openAppSettings()
    }
    return {
        couldExplainBefore = canExplain()
        launcher.launch(permission)
    }
}

/**
 * Runs an action that writes into the shared folders. Android 10 and later need no
 * permission for that; on 8 and 9 it has to be granted first, and nothing used to ask, so
 * every backup, gallery copy and video copy on those versions quietly failed.
 */
@Composable
fun rememberSharedStorageAction(onDenied: () -> Unit = {}): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pending
        pending = null
        if (granted) action?.invoke() else onDenied()
    }
    return { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            context.hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ) {
            action()
        } else {
            pending = action
            launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}
