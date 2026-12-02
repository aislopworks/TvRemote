package io.github.aislopworks.tvremote.ui

import android.view.HapticFeedbackConstants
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aislopworks.tvremote.core.RemoteKey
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
        topBar = {
            TopAppBar(
                title = { Text(device?.name ?: "Remote") },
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
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                RemoteButton("Power", Icons.Filled.PowerSettingsNew, { press(RemoteKey.POWER) }, enabled = on(RemoteKey.POWER),
                    container = Color(0xFFB3261E), content = Color.White)
                RemoteButton("Input", Icons.AutoMirrored.Filled.Input, { press(RemoteKey.INPUT) }, enabled = on(RemoteKey.INPUT))
                RemoteButton(if (showNumbers) "Hide numbers" else "Numbers", if (showNumbers) Icons.Filled.Close else Icons.Filled.Dialpad,
                    { showNumbers = !showNumbers }, enabled = true)
            }

            if (showNumbers) NumberPad(press, enabled = on(RemoteKey.NUM_0))

            DPad(press, enabled = on(RemoteKey.OK))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                RemoteButton("Back", Icons.AutoMirrored.Filled.Undo, { press(RemoteKey.BACK) }, enabled = on(RemoteKey.BACK))
                RemoteButton("Home", Icons.Filled.Home, { press(RemoteKey.HOME) }, enabled = on(RemoteKey.HOME))
                RemoteButton("Options", Icons.Filled.Menu, { press(RemoteKey.MENU) }, enabled = on(RemoteKey.MENU))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Rocker("Volume", "VOL", { press(RemoteKey.VOLUME_UP) }, { press(RemoteKey.VOLUME_DOWN) }, enabled = on(RemoteKey.VOLUME_UP))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    RemoteButton("Mute", Icons.AutoMirrored.Filled.VolumeOff, { press(RemoteKey.MUTE) }, enabled = on(RemoteKey.MUTE))
                    RemoteButton("Info", Icons.Filled.Info, { press(RemoteKey.INFO) }, enabled = on(RemoteKey.INFO))
                }
                Rocker("Channel", "CH", { press(RemoteKey.CHANNEL_UP) }, { press(RemoteKey.CHANNEL_DOWN) }, enabled = on(RemoteKey.CHANNEL_UP))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SmallButton("Rewind", Icons.Filled.FastRewind, { press(RemoteKey.REWIND) }, on(RemoteKey.REWIND), repeat = true)
                SmallButton("Play", Icons.Filled.PlayArrow, { press(RemoteKey.PLAY) }, on(RemoteKey.PLAY))
                SmallButton("Pause", Icons.Filled.Pause, { press(RemoteKey.PAUSE) }, on(RemoteKey.PAUSE))
                SmallButton("Stop", Icons.Filled.Stop, { press(RemoteKey.STOP) }, on(RemoteKey.STOP))
                SmallButton("Fast forward", Icons.Filled.FastForward, { press(RemoteKey.FAST_FORWARD) }, on(RemoteKey.FAST_FORWARD), repeat = true)
            }

            Text(
                "Tip: your phone's volume buttons also change the TV's volume.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DPad(press: (RemoteKey) -> Unit, enabled: Boolean) {
    val size = 216.dp
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(size)) {
        Box(Modifier.fillMaxSize()) {
            PadKey("Up", Icons.Filled.KeyboardArrowUp, { press(RemoteKey.UP) }, enabled, Modifier.align(Alignment.TopCenter))
            PadKey("Down", Icons.Filled.KeyboardArrowDown, { press(RemoteKey.DOWN) }, enabled, Modifier.align(Alignment.BottomCenter))
            PadKey("Left", Icons.AutoMirrored.Filled.KeyboardArrowLeft, { press(RemoteKey.LEFT) }, enabled, Modifier.align(Alignment.CenterStart))
            PadKey("Right", Icons.AutoMirrored.Filled.KeyboardArrowRight, { press(RemoteKey.RIGHT) }, enabled, Modifier.align(Alignment.CenterEnd))
            PressSurface(
                label = "OK",
                onPress = { press(RemoteKey.OK) },
                enabled = enabled,
                shape = CircleShape,
                container = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center).size(84.dp),
            ) {
                Text("OK", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun PadKey(label: String, icon: ImageVector, onPress: () -> Unit, enabled: Boolean, modifier: Modifier) {
    PressSurface(
        label = label,
        onPress = onPress,
        enabled = enabled,
        repeat = true,
        shape = CircleShape,
        container = Color.Transparent,
        modifier = modifier.size(66.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp))
    }
}

@Composable
private fun Rocker(label: String, short: String, onUp: () -> Unit, onDown: () -> Unit, enabled: Boolean) {
    Surface(
        shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.width(72.dp).alpha(if (enabled) 1f else 0.35f),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PressSurface("$label up", onUp, enabled, repeat = true, shape = CircleShape, container = Color.Transparent, modifier = Modifier.size(72.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
            Text(short, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PressSurface("$label down", onDown, enabled, repeat = true, shape = CircleShape, container = Color.Transparent, modifier = Modifier.size(72.dp)) {
                Icon(Icons.Filled.Remove, contentDescription = null)
            }
        }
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
                            modifier = Modifier.size(64.dp),
                        ) { Text(digit.toString(), style = MaterialTheme.typography.titleLarge) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteButton(
    label: String,
    icon: ImageVector,
    onPress: () -> Unit,
    enabled: Boolean,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PressSurface(label, onPress, enabled, shape = CircleShape, container = container, modifier = Modifier.size(64.dp)) {
            Icon(icon, contentDescription = null, tint = content)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun SmallButton(label: String, icon: ImageVector, onPress: () -> Unit, enabled: Boolean, repeat: Boolean = false, size: Dp = 52.dp) {
    PressSurface(label, onPress, enabled, repeat = repeat, shape = CircleShape,
        container = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.size(size)) {
        Icon(icon, contentDescription = null)
    }
}

/**
 * A button that reacts on finger-down (feels faster than on-release), gives a haptic tick, and
 * optionally repeats while held, like a real remote's volume button.
 */
@Composable
private fun PressSurface(
    label: String,
    onPress: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    repeat: Boolean = false,
    shape: Shape,
    container: Color,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val currentOnPress by rememberUpdatedState(onPress)
    var pressed by remember { mutableStateOf(false) }
    val pressedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)

    Surface(
        shape = shape,
        color = if (pressed) pressedColor else container,
        modifier = modifier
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
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

private const val REPEAT_START_MS = 450L
private const val REPEAT_EVERY_MS = 140L
