package com.dayone.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dayone.app.update.Updater

/** Whether the home screen has anything to say about [state]. Most of the time it doesn't. */
fun Updater.State.wantsAttention(): Boolean =
    this is Updater.State.Available || this is Updater.State.Ready || this is Updater.State.Installing

/** What is going on and what a tap would do about it, in one line. */
fun Updater.State.describe(): String = when (this) {
    Updater.State.Idle -> "Look for a newer version on GitHub"
    Updater.State.Checking -> "Checking…"
    Updater.State.UpToDate -> "You have the latest version"
    is Updater.State.Available ->
        "DayOne ${release.version} is out. Tap to download ${release.sizeBytes / 1_000_000} MB over mobile data."
    is Updater.State.Downloading -> "Downloading DayOne $version - ${(progress * 100).toInt()}%"
    is Updater.State.Ready -> "DayOne $version is ready. Tap to install - your photos and settings stay."
    is Updater.State.Installing ->
        if (confirm != null) "Android is waiting for your OK to install DayOne $version. Tap to answer."
        else "Installing DayOne $version…"
    is Updater.State.Failed -> "$message. Tap to try again."
}

/** What tapping the description does. */
fun Updater.act(state: Updater.State) {
    when (state) {
        is Updater.State.Available -> download(state.release)
        is Updater.State.Ready, is Updater.State.Installing -> installNow()
        Updater.State.Checking, is Updater.State.Downloading -> Unit
        else -> checkNow()
    }
}

@Composable
fun UpdateBanner(state: Updater.State, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.SystemUpdate, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(state.describe(), style = MaterialTheme.typography.bodySmall)
        }
    }
}
