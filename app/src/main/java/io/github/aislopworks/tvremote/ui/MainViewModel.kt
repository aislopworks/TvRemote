package io.github.aislopworks.tvremote.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.aislopworks.tvremote.TvRemoteApp
import io.github.aislopworks.tvremote.core.LocalNetwork
import io.github.aislopworks.tvremote.core.PairResult
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.core.TvBrand
import io.github.aislopworks.tvremote.core.TvController
import io.github.aislopworks.tvremote.core.TvDevice
import io.github.aislopworks.tvremote.core.TvException
import io.github.aislopworks.tvremote.core.discovery.DiscoveredTv
import io.github.aislopworks.tvremote.core.discovery.TvScanner
import io.github.aislopworks.tvremote.core.discovery.UnsupportedTv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.util.UUID

sealed interface Screen {
    data object Devices : Screen
    data object AddTv : Screen
    data class Pair(val draft: TvDevice) : Screen
    data class Remote(val deviceId: String) : Screen
    data object Settings : Screen
}

sealed interface PairState {
    data object Idle : PairState
    data class Working(val waitingForTv: Boolean) : PairState
    data object NeedsPin : PairState
    data class Failed(val message: String) : PairState
}

sealed interface ManualState {
    data object Idle : ManualState
    data object Detecting : ManualState
    data class Failed(val message: String, val canPickBrand: Boolean) : ManualState
}

data class DiscoveryState(
    val scanning: Boolean = false,
    val found: List<DiscoveredTv> = emptyList(),
    /** TVs that were found but can't be controlled, shown with the reason. */
    val unsupported: List<UnsupportedTv> = emptyList(),
    val scanned: Boolean = false,
)

/**
 * Holds all UI state. Only the Application is referenced (never an Activity), every coroutine
 * runs in [viewModelScope], and the open TV connection is closed when the remote screen is left
 * or the ViewModel is cleared, so nothing outlives the screen that needs it.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as TvRemoteApp).container
    private val repository = container.devices
    val updates = container.updates

    val devices: StateFlow<List<TvDevice>?> = repository.devices

    private val backStack = MutableStateFlow<List<Screen>>(listOf(Screen.Devices))
    val screen: StateFlow<Screen> = backStack
        .map { it.last() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Screen.Devices)

    private val _discovery = MutableStateFlow(DiscoveryState())
    val discovery: StateFlow<DiscoveryState> = _discovery.asStateFlow()

    private val _pairState = MutableStateFlow<PairState>(PairState.Idle)
    val pairState: StateFlow<PairState> = _pairState.asStateFlow()

    /** One-off messages shown in a snackbar, cleared by the UI once shown. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _manualState = MutableStateFlow<ManualState>(ManualState.Idle)
    val manualState: StateFlow<ManualState> = _manualState.asStateFlow()
    private var detectJob: Job? = null

    private var discoveryJob: Job? = null
    private var pairJob: Job? = null
    private var pairingController: TvController? = null

    private var remoteController: TvController? = null
    private var remoteJob: Job? = null
    private var keyQueue: Channel<RemoteKey>? = null

    init {
        updates.checkOnStartup()
        // Open the last-used TV straight away; that's what people want from bed.
        viewModelScope.launch {
            val saved = repository.devices.first { it != null }.orEmpty()
            val last = repository.lastDeviceId?.let { id -> saved.firstOrNull { it.id == id } }
            if (last != null && backStack.value == listOf(Screen.Devices)) openRemote(last.id)
        }
    }

    // region Navigation

    fun navigate(screen: Screen) {
        leaving(backStack.value.last(), screen)
        backStack.update { it + screen }
    }

    /** Returns false when there is nothing to go back to, so the system can close the app. */
    fun back(): Boolean {
        val stack = backStack.value
        if (stack.size <= 1) return false
        leaving(stack.last(), stack[stack.size - 2])
        backStack.value = stack.dropLast(1)
        return true
    }

    private fun replaceTop(screen: Screen) {
        leaving(backStack.value.last(), screen)
        backStack.update { it.dropLast(1) + screen }
    }

    private fun leaving(from: Screen, to: Screen) {
        if (from is Screen.Remote && to != from) closeRemote()
        if (from is Screen.Pair) cancelPairing()
        if (from is Screen.AddTv && to !is Screen.Pair) stopDiscovery()
    }

    // endregion

    // region Discovery

    fun startDiscovery() {
        if (discoveryJob?.isActive == true) return
        _discovery.update { it.copy(scanning = true) }
        discoveryJob = viewModelScope.launch {
            val wifi = getApplication<Application>().getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("tvremote-discovery").apply { setReferenceCounted(false) }
            try {
                lock.acquire()
                val result = container.scanner.scan(subnetHosts())
                _discovery.value = DiscoveryState(
                    scanning = false,
                    found = result.supported,
                    unsupported = result.unsupported,
                    scanned = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _discovery.value = DiscoveryState(scanning = false, scanned = true)
                _message.value = "Couldn't search the network. Are you connected to Wi-Fi?"
            } finally {
                if (lock.isHeld) lock.release()
                _discovery.update { it.copy(scanning = false) }
            }
        }
    }

    /** Every other address on the phone's current network, or none when it isn't on one. */
    private fun subnetHosts(): List<String> {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val link = cm.activeNetwork?.let(cm::getLinkProperties) ?: return emptyList()
        val own = link.linkAddresses.firstOrNull { it.address is Inet4Address && LocalNetwork.isLocal(it.address) }
            ?: return emptyList()
        return TvScanner.subnetHosts(own.address as Inet4Address, own.prefixLength)
    }

    /** Stops searching and forgets the results, so the next visit to "Add a TV" searches afresh. */
    private fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        _discovery.value = DiscoveryState()
        detectJob?.cancel()
        detectJob = null
        _manualState.value = ManualState.Idle
    }

    // endregion

    // region Adding and pairing

    /** Fallback when detection fails: the user picked the brand themselves. */
    fun addManually(name: String, address: String, brand: TvBrand) {
        val host = LocalNetwork.normalizeHost(address)
        if (host == null) {
            _manualState.value = ManualState.Failed(BAD_ADDRESS, canPickBrand = true)
            return
        }
        _manualState.value = ManualState.Idle
        startPairing(newDraft(name.ifBlank { brand.displayName }, host, brand))
    }

    /**
     * Works out which kind of TV is at a typed address, then moves on to pairing.
     * Progress and errors are reported through [manualState].
     */
    fun detectAndAdd(name: String, address: String) {
        val host = LocalNetwork.normalizeHost(address)
        if (host == null) {
            _manualState.value = ManualState.Failed(BAD_ADDRESS, canPickBrand = false)
            return
        }
        if (detectJob?.isActive == true) return
        _manualState.value = ManualState.Detecting
        detectJob = viewModelScope.launch {
            val found = container.brandDetector.detect(host)
            if (found == null) {
                _manualState.value = ManualState.Failed(
                    "No TV answered at $host. Check the address and that the TV is on, or choose the brand yourself.",
                    canPickBrand = true,
                )
            } else {
                _manualState.value = ManualState.Idle
                startPairing(newDraft(name.ifBlank { found.name }, found.host, found.brand))
            }
        }
    }

    fun clearManualError() {
        if (_manualState.value is ManualState.Failed) _manualState.value = ManualState.Idle
    }

    fun addDiscovered(tv: DiscoveredTv) = startPairing(newDraft(tv.name, tv.host, tv.brand))

    private fun newDraft(name: String, host: String, brand: TvBrand): TvDevice {
        // Re-pairing a TV that's already saved keeps its id, so it's updated rather than duplicated.
        val existing = devices.value.orEmpty().firstOrNull { it.host == host && it.brand == brand }
        return existing?.copy(name = name, authToken = null, preSharedKey = null)
            ?: TvDevice(id = UUID.randomUUID().toString(), name = name.take(60), host = host, brand = brand)
    }

    fun repair(device: TvDevice) = startPairing(device.copy(authToken = null))

    private fun startPairing(draft: TvDevice) {
        _pairState.value = PairState.Idle
        val current = backStack.value.last()
        if (current is Screen.Pair) replaceTop(Screen.Pair(draft)) else navigate(Screen.Pair(draft))
    }

    /**
     * Starts or continues pairing. [preSharedKey] is for Sony TVs set to use a key;
     * [pin] is the code the TV is showing.
     */
    fun pair(draft: TvDevice, preSharedKey: String? = null, pin: String? = null) {
        if (pairJob?.isActive == true) return
        val device = draft.copy(preSharedKey = preSharedKey?.trim()?.takeIf { it.isNotEmpty() })
        val waitsForTv = pin == null && (device.brand == TvBrand.LG || device.brand == TvBrand.SAMSUNG)
        _pairState.value = PairState.Working(waitingForTv = waitsForTv)
        pairJob = viewModelScope.launch {
            // Keep the same controller between "ask for PIN" and "send PIN".
            val controller = pairingController?.takeIf { it.device == device }
                ?: container.controllers.create(device).also {
                    pairingController?.close()
                    pairingController = it
                }
            when (val result = controller.pair(pin)) {
                is PairResult.Paired -> {
                    pairingController = null
                    controller.close()
                    try {
                        repository.save(result.device)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _pairState.value = PairState.Failed("Paired, but couldn't save the TV on this phone.")
                        return@launch
                    }
                    _pairState.value = PairState.Idle
                    stopDiscovery()
                    // Set directly: going through back() would cancel this very job.
                    backStack.value = listOf(Screen.Devices)
                    openRemote(result.device.id)
                }
                PairResult.PinRequired -> _pairState.value = PairState.NeedsPin
                is PairResult.Failed -> _pairState.value = PairState.Failed(result.reason)
            }
        }
    }

    private fun cancelPairing() {
        pairJob?.cancel()
        pairJob = null
        pairingController?.close()
        pairingController = null
        _pairState.value = PairState.Idle
    }

    // endregion

    // region Remote

    fun openRemote(deviceId: String) {
        repository.lastDeviceId = deviceId
        navigate(Screen.Remote(deviceId))
        val device = repository.find(deviceId) ?: return
        startController(device)
        // Quietly renew a login that expires (Sony PIN pairing) while it still works.
        viewModelScope.launch {
            val renewed = remoteController?.refreshCredentials() ?: return@launch
            try {
                repository.save(renewed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            if (screen.value == Screen.Remote(deviceId)) startController(renewed)
        }
    }

    private fun startController(device: TvDevice) {
        closeRemote()
        val controller = container.controllers.create(device)
        val queue = Channel<RemoteKey>(capacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        remoteController = controller
        keyQueue = queue
        // One worker sends presses in order, so fast taps never arrive out of order.
        remoteJob = viewModelScope.launch {
            for (key in queue) {
                try {
                    controller.send(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TvException) {
                    _message.value = e.message
                    if (e.kind == TvException.Kind.NOT_PAIRED) {
                        // Take the user straight to pairing instead of leaving dead buttons.
                        repair(device)
                        return@launch
                    }
                } catch (e: Exception) {
                    _message.value = "Something went wrong talking to the TV."
                }
            }
        }
    }

    fun supportedKeys(deviceId: String): Set<RemoteKey> {
        val controller = remoteController
        return if (controller != null && controller.device.id == deviceId) controller.supportedKeys else RemoteKey.entries.toSet()
    }

    fun press(key: RemoteKey) {
        keyQueue?.trySend(key)
    }

    val isRemoteOpen: Boolean get() = screen.value is Screen.Remote

    private fun closeRemote() {
        keyQueue?.close()
        keyQueue = null
        remoteJob?.cancel()
        remoteJob = null
        remoteController?.close()
        remoteController = null
    }

    fun removeDevice(device: TvDevice) {
        viewModelScope.launch {
            if (repository.lastDeviceId == device.id) repository.lastDeviceId = null
            runCatching { repository.remove(device.id) }
                .onFailure { _message.value = "Couldn't remove the TV." }
        }
    }

    fun renameDevice(device: TvDevice, name: String) {
        val trimmed = name.trim().take(60)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { repository.save(device.copy(name = trimmed)) }
                .onFailure { _message.value = "Couldn't rename the TV." }
        }
    }

    // endregion

    fun messageShown() {
        _message.value = null
    }

    private companion object {
        const val BAD_ADDRESS = "That doesn't look like an IP address. It should look like 192.168.1.23."
    }

    override fun onCleared() {
        closeRemote()
        cancelPairing()
        super.onCleared()
    }
}
