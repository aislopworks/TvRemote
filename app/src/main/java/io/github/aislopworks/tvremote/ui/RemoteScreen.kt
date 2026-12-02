package io.github.aislopworks.tvremote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Input
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.core.TvDevice
import io.github.aislopworks.tvremote.ui.theme.AccentBrush
import io.github.aislopworks.tvremote.ui.theme.GlassBorder
import io.github.aislopworks.tvremote.ui.theme.PowerRed
import io.github.aislopworks.tvremote.ui.theme.clearTopBarColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(viewModel: MainViewModel, deviceId: String) {
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val device = devices?.firstOrNull { it.id == deviceId }
    val supported = remember(device) { viewModel.supportedKeys(deviceId) }
    var showNumbers by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = clearTopBarColors(),
                title = {},
                navigationIcon = {
                    IconButton(onClick = { viewModel.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ViewList, contentDescription = "My TVs")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.navigate(Screen.Settings) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
    ) { padding ->
        if (device == null) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (devices != null) {
                    Text("This TV was removed.")
                    Button(onClick = { viewModel.back() }, modifier = Modifier.padding(top = 16.dp)) { Text("Back to my TVs") }
                }
            }
            return@Scaffold
        }

        val press: (RemoteKey) -> Unit = viewModel::press
        fun on(key: RemoteKey) = key in supported

        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Header(device, powerEnabled = on(RemoteKey.POWER)) { press(RemoteKey.POWER) }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LabeledButton("Input", Icons.AutoMirrored.Filled.Input, on(RemoteKey.INPUT)) { press(RemoteKey.INPUT) }
                LabeledButton("Home", Icons.Filled.Home, on(RemoteKey.HOME)) { press(RemoteKey.HOME) }
                LabeledButton("Options", Icons.Filled.Menu, on(RemoteKey.MENU)) { press(RemoteKey.MENU) }
                LabeledButton(if (showNumbers) "Close" else "123", if (showNumbers) Icons.Filled.Close else Icons.Filled.Dialpad, true) {
                    showNumbers = !showNumbers
                }
            }

            if (showNumbers) NumberPad(press, enabled = on(RemoteKey.NUM_0))

            DPad(press, enabled = on(RemoteKey.OK))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Rocker("Volume", "VOL", { press(RemoteKey.VOLUME_UP) }, { press(RemoteKey.VOLUME_DOWN) }, enabled = on(RemoteKey.VOLUME_UP))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    LabeledButton("Back", Icons.AutoMirrored.Filled.Undo, on(RemoteKey.BACK)) { press(RemoteKey.BACK) }
                    LabeledButton("Mute", Icons.AutoMirrored.Filled.VolumeOff, on(RemoteKey.MUTE)) { press(RemoteKey.MUTE) }
                    LabeledButton("Info", Icons.Filled.Info, on(RemoteKey.INFO)) { press(RemoteKey.INFO) }
                }
                Rocker("Channel", "CH", { press(RemoteKey.CHANNEL_UP) }, { press(RemoteKey.CHANNEL_DOWN) }, enabled = on(RemoteKey.CHANNEL_UP))
            }

            MediaBar(press, ::on)

            Text(
                "Your phone's volume buttons also change the TV's volume.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Header(device: TvDevice, powerEnabled: Boolean, onPower: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(device.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Text(
                    "${device.brand.displayName} · ${device.host}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        PressSurface(
            label = "Power",
            onPress = onPower,
            enabled = powerEnabled,
            shape = CircleShape,
            container = PowerRed,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            modifier = Modifier.size(60.dp),
        ) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun DPad(press: (RemoteKey) -> Unit, enabled: Boolean) {
    val ring = Brush.radialGradient(
        listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainer),
    )
    Box(
        Modifier
            .size(236.dp)
            .clip(CircleShape)
            .background(ring)
            .border(GlassBorder, CircleShape),
    ) {
        PadKey("Up", Icons.Filled.KeyboardArrowUp, { press(RemoteKey.UP) }, enabled, Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
        PadKey("Down", Icons.Filled.KeyboardArrowDown, { press(RemoteKey.DOWN) }, enabled, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        PadKey("Left", Icons.AutoMirrored.Filled.KeyboardArrowLeft, { press(RemoteKey.LEFT) }, enabled, Modifier.align(Alignment.CenterStart).padding(start = 6.dp))
        PadKey("Right", Icons.AutoMirrored.Filled.KeyboardArrowRight, { press(RemoteKey.RIGHT) }, enabled, Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
        PressSurface(
            label = "OK",
            onPress = { press(RemoteKey.OK) },
            enabled = enabled,
            shape = CircleShape,
            brush = AccentBrush,
            modifier = Modifier.align(Alignment.Center).size(92.dp),
        ) {
            Text("OK", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun PadKey(label: String, icon: ImageVector, onPress: () -> Unit, enabled: Boolean, modifier: Modifier) {
    PressSurface(label, onPress, enabled, repeat = true, shape = CircleShape, container = Color.Transparent, modifier = modifier.size(64.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(38.dp))
    }
}

@Composable
private fun Rocker(label: String, short: String, onUp: () -> Unit, onDown: () -> Unit, enabled: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(38.dp))
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainer)))
            .border(GlassBorder, RoundedCornerShape(38.dp))
            .alpha(if (enabled) 1f else 0.35f),
    ) {
        PressSurface("$label up", onUp, enabled, repeat = true, shape = CircleShape, container = Color.Transparent, modifier = Modifier.size(76.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null)
        }
        Text(short, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        PressSurface("$label down", onDown, enabled, repeat = true, shape = CircleShape, container = Color.Transparent, modifier = Modifier.size(76.dp)) {
            Icon(Icons.Filled.Remove, contentDescription = null)
        }
    }
}

@Composable
private fun MediaBar(press: (RemoteKey) -> Unit, on: (RemoteKey) -> Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f))
            .border(GlassBorder, RoundedCornerShape(32.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        MediaKey("Rewind", Icons.Filled.FastRewind, on(RemoteKey.REWIND), repeat = true) { press(RemoteKey.REWIND) }
        MediaKey("Play", Icons.Filled.PlayArrow, on(RemoteKey.PLAY)) { press(RemoteKey.PLAY) }
        MediaKey("Pause", Icons.Filled.Pause, on(RemoteKey.PAUSE)) { press(RemoteKey.PAUSE) }
        MediaKey("Stop", Icons.Filled.Stop, on(RemoteKey.STOP)) { press(RemoteKey.STOP) }
        MediaKey("Fast forward", Icons.Filled.FastForward, on(RemoteKey.FAST_FORWARD), repeat = true) { press(RemoteKey.FAST_FORWARD) }
    }
}

@Composable
private fun MediaKey(label: String, icon: ImageVector, enabled: Boolean, repeat: Boolean = false, onPress: () -> Unit) {
    PressSurface(label, onPress, enabled, repeat = repeat, shape = CircleShape, container = Color.Transparent, modifier = Modifier.size(52.dp)) {
        Icon(icon, contentDescription = null)
    }
}

@Composable
private fun NumberPad(press: (RemoteKey) -> Unit, enabled: Boolean) {
    val rows = listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9), listOf(null, 0, null))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                row.forEach { digit ->
                    if (digit == null) {
                        Spacer(Modifier.size(64.dp))
                    } else {
                        PressSurface(
                            label = digit.toString(),
                            onPress = { press(RemoteKey.number(digit)) },
                            enabled = enabled,
                            shape = CircleShape,
                            container = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = GlassBorder,
                            modifier = Modifier.size(64.dp),
                        ) { Text(digit.toString(), style = MaterialTheme.typography.titleLarge) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledButton(label: String, icon: ImageVector, enabled: Boolean, onPress: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PressSurface(
            label = label,
            onPress = onPress,
            enabled = enabled,
            shape = RoundedCornerShape(20.dp),
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = GlassBorder,
            modifier = Modifier.size(56.dp),
        ) {
            Icon(icon, contentDescription = null)
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * A button that reacts on finger-down (feels faster than on-release), gives a haptic tick,
 * shrinks slightly while pressed, and optionally repeats while held, like a real remote.
 */
@Composable
private fun PressSurface(
    label: String,
    onPress: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    repeat: Boolean = false,
    shape: Shape,
    container: Color = Color.Transparent,
    brush: Brush? = null,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val currentOnPress by rememberUpdatedState(onPress)
    var pressed by remember { mutableStateOf(false) }
    val pressedOverlay = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)

    Surface(
        shape = shape,
        color = if (pressed && brush == null) pressedOverlay else container,
        border = border,
        modifier = modifier
            .scale(if (pressed) 0.94f else 1f)
            .alpha(if (enabled) 1f else 0.35f)
            .semantics {
                contentDescription = label
                role = Role.Button
                if (enabled) {
                    onClick(label) { currentOnPress(); true }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled, repeat) {
                if (!enabled) return@pointerInput
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        currentOnPress()
                        val repeater = if (repeat) {
                            launch {
                                delay(REPEAT_START_MS)
                                while (isActive) {
                                    currentOnPress()
                                    delay(REPEAT_EVERY_MS)
                                }
                            }
                        } else {
                            null
                        }
                        waitForUpOrCancellation()
                        repeater?.cancel()
                        pressed = false
                    }
                }
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = if (brush != null) Modifier.background(brush) else Modifier,
        ) { content() }
    }
}

private const val REPEAT_START_MS = 450L
private const val REPEAT_EVERY_MS = 140L
