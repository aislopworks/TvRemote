package io.github.aislopworks.tvremote.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.aislopworks.tvremote.core.TvDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Saved TVs, kept in an encrypted file. Reads happen once at startup; every change is written
 * atomically so a crash mid-save can't corrupt the list.
 */
class DeviceRepository(
    context: Context,
    private val secureStore: SecureStore,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val file = AtomicFile(File(appContext.filesDir, "devices.enc"))
    private val prefs = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(TvDevice.serializer())
    private val writeMutex = Mutex()

    private val _devices = MutableStateFlow<List<TvDevice>?>(null)

    /** Null until the saved list has been read. */
    val devices: StateFlow<List<TvDevice>?> = _devices.asStateFlow()

    /** A random id for this install, sent to TVs that keep a list of paired phones. */
    val clientId: String by lazy {
        prefs.getString(KEY_CLIENT_ID, null) ?: "CouchRemote:${UUID.randomUUID()}".also {
            prefs.edit().putString(KEY_CLIENT_ID, it).apply()
        }
    }

    var lastDeviceId: String?
        get() = prefs.getString(KEY_LAST_DEVICE, null)
        set(value) = prefs.edit().putString(KEY_LAST_DEVICE, value).apply()

    init {
        scope.launch(Dispatchers.IO) { _devices.value = read() }
    }

    fun find(id: String): TvDevice? = _devices.value?.firstOrNull { it.id == id }

    /** Adds the device, or replaces the saved one with the same id. */
    suspend fun save(device: TvDevice) = update { list ->
        val index = list.indexOfFirst { it.id == device.id }
        if (index >= 0) list.toMutableList().apply { set(index, device) } else list + device
    }

    suspend fun remove(id: String) = update { list -> list.filterNot { it.id == id } }

    private suspend fun update(change: (List<TvDevice>) -> List<TvDevice>) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val current = _devices.value ?: read()
            val updated = change(current)
            write(updated)
            _devices.value = updated
        }
    }

    private fun read(): List<TvDevice> {
        if (!file.baseFile.exists()) return emptyList()
        return try {
            val plain = secureStore.decrypt(file.readFully()) ?: run {
                Log.w(TAG, "Saved TVs couldn't be decrypted; starting fresh")
                return emptyList()
            }
            json.decodeFromString(serializer, plain.decodeToString())
        } catch (e: Exception) {
            Log.w(TAG, "Saved TVs couldn't be read; starting fresh", e)
            emptyList()
        }
    }

    private fun write(devices: List<TvDevice>) {
        val blob = secureStore.encrypt(json.encodeToString(serializer, devices).encodeToByteArray())
        val out = file.startWrite()
        try {
            out.write(blob)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private companion object {
        const val TAG = "DeviceRepository"
        const val KEY_CLIENT_ID = "client_id"
        const val KEY_LAST_DEVICE = "last_device"
    }
}
