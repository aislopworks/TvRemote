package io.github.aislopworks.tvremote.core

import io.github.aislopworks.tvremote.core.androidtv.AndroidTvController
import io.github.aislopworks.tvremote.core.androidtv.TlsIdentity
import io.github.aislopworks.tvremote.core.lg.LgWebOsController
import io.github.aislopworks.tvremote.core.roku.RokuController
import io.github.aislopworks.tvremote.core.samsung.SamsungController
import io.github.aislopworks.tvremote.core.sony.SonyBraviaController
import okhttp3.OkHttpClient

/**
 * Builds the right [TvController] for a device.
 *
 * @param http shared client for plain HTTP on the local network.
 * @param clientId stable id for this phone, sent to TVs that keep a list of paired devices.
 * @param clientName human-readable name the TV shows for this phone.
 */
class ControllerFactory(
    private val http: OkHttpClient,
    private val clientId: String,
    private val clientName: String,
    /** Supplies this phone's TLS client identity for Android TV. Created lazily on first use. */
    private val androidTvIdentity: () -> TlsIdentity,
) {
    /** Client used only for TVs with self-signed certificates on the local network. */
    private val localTlsHttp: OkHttpClient by lazy { LocalNetwork.selfSignedClient(http) }

    fun create(device: TvDevice): TvController = when (device.brand) {
        TvBrand.SONY -> SonyBraviaController(device, http, clientId, clientName)
        TvBrand.ANDROID_TV -> AndroidTvController(device, androidTvIdentity, clientName)
        TvBrand.ROKU -> RokuController(device, http)
        TvBrand.LG -> LgWebOsController(device, http, localTlsHttp)
        TvBrand.SAMSUNG -> SamsungController(device, localTlsHttp, clientName)
    }
}
