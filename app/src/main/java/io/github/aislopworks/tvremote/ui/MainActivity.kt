package io.github.aislopworks.tvremote.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.ui.theme.TvRemoteTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TvRemoteTheme {
                App(viewModel = viewModel, onExit = ::finish)
            }
        }
    }

    /** While the remote is open, the phone's own volume buttons change the TV's volume. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val key = volumeKey(keyCode) ?: return super.onKeyDown(keyCode, event)
        // Holding the button sends repeated key-down events, which repeat on the TV too.
        viewModel.press(key)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        volumeKey(keyCode) != null || super.onKeyUp(keyCode, event)

    private fun volumeKey(keyCode: Int): RemoteKey? {
        if (!viewModel.isRemoteOpen) return null
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> RemoteKey.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> RemoteKey.VOLUME_DOWN
            else -> null
        }
    }
}
