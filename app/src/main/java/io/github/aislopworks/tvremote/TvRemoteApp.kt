package io.github.aislopworks.tvremote

import android.app.Application
import android.os.Build
import io.github.aislopworks.tvremote.core.ControllerFactory
import io.github.aislopworks.tvremote.core.LocalNetwork
import io.github.aislopworks.tvremote.core.discovery.BrandDetector
import io.github.aislopworks.tvremote.core.discovery.SsdpDiscovery
import io.github.aislopworks.tvremote.core.discovery.TvScanner
import io.github.aislopworks.tvremote.data.AndroidTvIdentity
import io.github.aislopworks.tvremote.data.DeviceRepository
import io.github.aislopworks.tvremote.data.SecureStore
import io.github.aislopworks.tvremote.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class TvRemoteApp : Application() {
    /** Created on first use and lives as long as the process. Holds no Activity references. */
    val container: AppContainer by lazy { AppContainer(this) }
}

/** The app's long-lived objects, created once. Only ever holds the Application context. */
class AppContainer(app: Application) {
    /** For work that must outlive a screen, such as saving or an update download. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Plain HTTP and WebSockets to TVs on the local network. */
    val tvHttp = LocalNetwork.defaultClient()

    val devices = DeviceRepository(app, SecureStore(), appScope)

    val controllers = ControllerFactory(
        http = tvHttp,
        clientId = devices.clientId,
        clientName = "${app.getString(R.string.app_name)} (${Build.MODEL})".take(40),
        androidTvIdentity = AndroidTvIdentity::get,
    )

    val brandDetector = BrandDetector(tvHttp)

    val scanner = TvScanner(SsdpDiscovery(tvHttp), brandDetector)

    val updates = UpdateManager(app, appScope)
}
