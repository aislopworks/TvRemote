package io.github.aislopworks.tvremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aislopworks.tvremote.ui.theme.GlassBorder
import io.github.aislopworks.tvremote.ui.theme.clearTopBarColors
import io.github.aislopworks.tvremote.BuildConfig
import io.github.aislopworks.tvremote.update.UpdateState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val update by viewModel.updates.state.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = clearTopBarColors(),
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("Updates") {
                Text("You have Couch Remote version ${BuildConfig.VERSION_NAME}.")
                Text(
                    "The app checks for a new version each time it starts.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                val busy = update is UpdateState.Checking || update is UpdateState.Downloading || update is UpdateState.Installing
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { viewModel.updates.check(userInitiated = true) }, enabled = !busy) { Text("Check for updates") }
                    if (update is UpdateState.Checking) {
                        CircularProgressIndicator(Modifier.padding(start = 16.dp).size(20.dp), strokeWidth = 2.dp)
                    }
                }
                if (update == UpdateState.UpToDate) Text("You're up to date.", color = MaterialTheme.colorScheme.primary)
            }

            Section("Setting up a Sony Bravia") {
                Text("1. On the TV, open Settings > Network > Home network setup.")
                Text("2. Under Remote device / Renderer, turn on Renderer function and Renderer access permission.")
                Text("3. Under IP control, set Authentication to \"Normal and Pre-Shared Key\" (or \"Normal\" for PIN only).")
                Text("4. Optional: set a Pre-Shared Key, such as 0000, and use it in this app. It never expires.")
                Text("5. To switch the TV on from the phone: Settings > Network > Remote start, turn it on.")
            }

            Section("Privacy") {
                Text(
                    "No ads, no analytics, no tracking, no accounts. The app only talks to TVs on your home Wi-Fi " +
                        "and to GitHub to look for updates. Pairing keys are stored encrypted on this phone.",
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f)), border = GlassBorder) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
