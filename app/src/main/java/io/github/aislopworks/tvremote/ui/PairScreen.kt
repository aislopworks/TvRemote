package io.github.aislopworks.tvremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aislopworks.tvremote.ui.theme.clearTopBarColors
import io.github.aislopworks.tvremote.core.TvBrand
import io.github.aislopworks.tvremote.core.TvDevice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairScreen(viewModel: MainViewModel, draft: TvDevice) {
    val state by viewModel.pairState.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = clearTopBarColors(),
                title = { Text("Connect to ${draft.name}") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("${draft.brand.displayName} at ${draft.host}", color = MaterialTheme.colorScheme.onSurfaceVariant)

            when (val s = state) {
                is PairState.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(
                        if (s.waitingForTv) "Look at your TV and choose Accept / Allow." else "Connecting…",
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
                PairState.NeedsPin -> PinEntry(androidTv = draft.brand == TvBrand.ANDROID_TV) { pin -> viewModel.pair(draft, pin = pin) }
                is PairState.Failed -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    PairOptions(draft, viewModel)
                }
                PairState.Idle -> PairOptions(draft, viewModel)
            }
        }
    }
}

@Composable
private fun PairOptions(draft: TvDevice, viewModel: MainViewModel) {
    when (draft.brand) {
        TvBrand.SONY -> SonyOptions(onPin = { viewModel.pair(draft) }, onKey = { viewModel.pair(draft, preSharedKey = it) })
        TvBrand.ROKU -> {
            Text("Roku needs no pairing. If it fails, allow \"Control by mobile apps\" in the Roku's settings.")
            Button(onClick = { viewModel.pair(draft) }, modifier = Modifier.fillMaxWidth()) { Text("Connect") }
        }
        TvBrand.ANDROID_TV -> {
            Text("Tap Connect and your TV will show a 6-character code. You'll type it on the next screen.")
            Button(onClick = { viewModel.pair(draft) }, modifier = Modifier.fillMaxWidth()) { Text("Connect") }
        }
        TvBrand.LG, TvBrand.SAMSUNG -> {
            Text("When you tap Connect, your TV will ask whether to allow this phone. Choose Accept / Allow with the TV's own remote.")
            Button(onClick = { viewModel.pair(draft) }, modifier = Modifier.fillMaxWidth()) { Text("Connect") }
        }
    }
}

@Composable
private fun SonyOptions(onPin: () -> Unit, onKey: (String) -> Unit) {
    var key by rememberSaveable { mutableStateOf("") }

    Text("Easiest: use a PIN", style = MaterialTheme.typography.titleMedium)
    Text("Tap below and your TV will show a 4-digit PIN. You'll type it on the next screen.")
    Button(onClick = onPin, modifier = Modifier.fillMaxWidth()) { Text("Show PIN on TV") }

    HorizontalDivider()

    Text("Or: use a pre-shared key", style = MaterialTheme.typography.titleMedium)
    Text(
        "If you set a pre-shared key on the TV (Settings > Network > Home network setup > IP control), type it here. " +
            "A key never expires, so you won't need to pair again.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = key,
        onValueChange = { key = it.take(64) },
        label = { Text("Pre-shared key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (key.isNotBlank()) onKey(key) }),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(onClick = { onKey(key) }, enabled = key.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Connect with key") }
}

@Composable
private fun PinEntry(androidTv: Boolean, onSubmit: (String) -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    // Sony shows a 4-digit PIN; Android TV shows 6 characters made of 0-9 and A-F.
    val minLength = if (androidTv) 6 else 4
    Text(if (androidTv) "Type the code shown on your TV" else "Type the PIN shown on your TV", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = pin,
        onValueChange = { value ->
            pin = if (androidTv) {
                value.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
            } else {
                value.filter(Char::isDigit).take(8)
            }
        },
        label = { Text(if (androidTv) "Code" else "PIN") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (androidTv) KeyboardType.Ascii else KeyboardType.NumberPassword,
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { if (pin.length >= minLength) onSubmit(pin) }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onSubmit(pin) }, enabled = pin.length >= minLength, modifier = Modifier.fillMaxWidth()) { Text("Connect") }
}
