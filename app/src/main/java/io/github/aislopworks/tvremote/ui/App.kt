package io.github.aislopworks.tvremote.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aislopworks.tvremote.update.UpdateState
import io.github.aislopworks.tvremote.update.UpdateManager

@Composable
fun App(viewModel: MainViewModel, onExit: () -> Unit) {
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    BackHandler {
        if (!viewModel.back()) onExit()
    }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        viewModel.messageShown()
        snackbar.showSnackbar(text)
    }

    Box(Modifier.fillMaxSize()) {
        when (val s = screen) {
            Screen.Devices -> DevicesScreen(viewModel)
            Screen.AddTv -> AddTvScreen(viewModel)
            is Screen.Pair -> PairScreen(viewModel, s.draft)
            is Screen.Remote -> RemoteScreen(viewModel, s.deviceId)
            Screen.Settings -> SettingsScreen(viewModel)
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
        )
        UpdateDialogs(viewModel.updates)
    }
}

/** Pop-ups for the update flow. Shown on any screen, because the check runs at startup. */
@Composable
private fun UpdateDialogs(updates: UpdateManager) {
    val state by updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = updates::dismiss,
            title = { Text("Update available") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text("Version ${s.release.versionName} is ready to install.")
                    if (s.release.notes.isNotBlank()) {
                        Text(s.release.notes, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { updates.download(s.release) }) { Text("Update") } },
            dismissButton = { TextButton(onClick = updates::dismiss) { Text("Later") } },
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading update") },
            text = {
                val progress = s.progress
                if (progress == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = updates::cancel) { Text("Cancel") } },
        )

        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = updates::dismiss,
            title = { Text("One-time permission") },
            text = {
                Text(
                    "To install updates, Android needs you to allow this app to install apps. " +
                        "Tap \"Open settings\", switch on \"Allow from this source\", then come back and tap \"Continue\".",
                )
            },
            confirmButton = { TextButton(onClick = { updates.download(s.release) }) { Text("Continue") } },
            dismissButton = {
                TextButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}"),
                        )
                        try {
                            context.startActivity(intent)
                        } catch (e: ActivityNotFoundException) {
                            context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                        }
                    },
                ) { Text("Open settings") }
            },
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = updates::dismiss,
            title = { Text("Update") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = updates::dismiss) { Text("OK") } },
        )

        UpdateState.Idle, UpdateState.UpToDate, UpdateState.Installing, is UpdateState.Checking -> Unit
    }
}
