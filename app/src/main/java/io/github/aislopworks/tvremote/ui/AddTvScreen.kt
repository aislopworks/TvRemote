package io.github.aislopworks.tvremote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aislopworks.tvremote.ui.theme.GlassBorder
import io.github.aislopworks.tvremote.ui.theme.clearTopBarColors
import io.github.aislopworks.tvremote.core.TvBrand

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTvScreen(viewModel: MainViewModel) {
    val discovery by viewModel.discovery.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (!discovery.scanned) viewModel.startDiscovery()
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = clearTopBarColors(),
                title = { Text("Add a TV") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("TVs on your Wi-Fi", style = MaterialTheme.typography.titleMedium)
            when {
                discovery.scanning -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Checking every device on your Wi-Fi. This takes about 15 seconds…", modifier = Modifier.padding(start = 12.dp))
                }
                discovery.found.isEmpty() && discovery.unsupported.isEmpty() -> Text(
                    "No TVs found. Check the TV is on and on the same Wi-Fi as this phone, or type its address below.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            discovery.found.forEach { tv ->
                Card(
                    Modifier.fillMaxWidth().clickable { viewModel.addDiscovered(tv) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f)),
                    border = GlassBorder,
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(tv.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${tv.brand.displayName} · ${tv.host}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            discovery.unsupported.forEach { tv ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f)),
                    border = GlassBorder,
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(tv.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${tv.brand.displayName} · ${tv.host} · not supported",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(tv.brand.reason, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
            OutlinedButton(onClick = viewModel::startDiscovery, enabled = !discovery.scanning) { Text("Search again") }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ManualEntry(viewModel)
        }
    }
}

@Composable
private fun ManualEntry(viewModel: MainViewModel) {
    val state by viewModel.manualState.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var pickBrand by rememberSaveable { mutableStateOf(false) }
    var brand by rememberSaveable { mutableStateOf(TvBrand.SONY) }
    val failed = state as? ManualState.Failed
    val detecting = state == ManualState.Detecting

    Text("Or type the TV's address", style = MaterialTheme.typography.titleMedium)
    Text(
        "The app works out the brand by itself. On a Sony Bravia, Settings > Network > Advanced settings > Network status shows the IP address.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = address,
        onValueChange = { address = it.take(64); viewModel.clearManualError() },
        label = { Text("IP address, e.g. 192.168.1.23") },
        singleLine = true,
        isError = failed != null,
        supportingText = if (failed != null) {
            { Text(failed.message) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(60) },
        label = { Text("Name (optional), e.g. Bedroom TV") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )

    if (pickBrand) {
        Column(Modifier.selectableGroup()) {
            TvBrand.entries.forEach { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == brand, onClick = { brand = option }, role = Role.RadioButton)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == brand, onClick = null)
                    Text(option.displayName + if (option.isBeta) " (beta)" else "", modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        Button(
            onClick = { viewModel.addManually(name, address, brand) },
            enabled = address.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Next") }
    } else {
        Button(
            onClick = { viewModel.detectAndAdd(name, address) },
            enabled = address.isNotBlank() && !detecting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (detecting) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Text("Looking for the TV…", modifier = Modifier.padding(start = 12.dp))
            } else {
                Text("Find TV")
            }
        }
        if (failed?.canPickBrand == true) {
            TextButton(onClick = { pickBrand = true }) { Text("Choose the brand myself") }
        }
    }
}
