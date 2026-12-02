package io.github.aislopworks.tvremote.core

import io.github.aislopworks.tvremote.core.sony.SonyBraviaController
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SonyBraviaControllerTest {
    private val server = MockWebServer()
    private val http = LocalNetwork.defaultClient()

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun device(psk: String? = null, token: String? = null) = TvDevice(
        id = "1", name = "TV", host = server.hostName, brand = TvBrand.SONY,
        preSharedKey = psk, authToken = token,
    )

    private fun controller(d: TvDevice) = SonyBraviaController(d, http, "TvRemote:test", "Test phone", server.url("/sony").toString().trimEnd('/'))

    @Test fun `pin pairing asks for pin then stores the cookie`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":[401,"Unauthorized"],"id":1}"""))
        server.enqueue(
            MockResponse().setBody("""{"result":[],"id":2}""")
                .addHeader("Set-Cookie", "auth=abc123; Path=/sony/; Max-Age=1209600"),
        )
        server.enqueue(MockResponse().setBody("""{"result":[{"macAddr":"10:20:30:40:50:60"}],"id":3}"""))

        val c = controller(device())
        assertEquals(PairResult.PinRequired, c.pair())
        val paired = c.pair("1234") as PairResult.Paired
        assertEquals("abc123", paired.device.authToken)
        assertEquals("10:20:30:40:50:60", paired.device.macAddress)

        server.takeRequest()
        val withPin = server.takeRequest()
        assertEquals("Basic OjEyMzQ=", withPin.getHeader("Authorization"))
        assertTrue(withPin.body.readUtf8().contains("actRegister"))
        assertEquals("auth=abc123", server.takeRequest().getHeader("Cookie"))
    }

    @Test fun `wrong pre-shared key fails`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":[403,"Forbidden"],"id":1}"""))
        val result = controller(device(psk = "nope")).pair()
        assertTrue(result is PairResult.Failed)
        assertEquals("nope", server.takeRequest().getHeader("X-Auth-PSK"))
    }

    @Test fun `keys use the codes the TV reports`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":[{"bundled":true,"type":"RM-J1100"},[{"name":"VolumeUp","value":"TVCODE=="}]],"id":1}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(200))

        val c = controller(device(psk = "0000"))
        c.send(RemoteKey.VOLUME_UP)
        c.send(RemoteKey.MUTE) // not in the TV's list: falls back to the built-in code

        server.takeRequest() // getRemoteControllerInfo
        val ircc = server.takeRequest()
        assertEquals("/sony/IRCC", ircc.path)
        assertEquals("\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"", ircc.getHeader("SOAPACTION"))
        assertTrue(ircc.body.readUtf8().contains("<IRCCCode>TVCODE==</IRCCCode>"))
        assertTrue(server.takeRequest().body.readUtf8().contains("AAAAAQAAAAEAAAAUAw=="))
    }

    @Test fun `expired login asks to pair again`() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":[{},[]],"id":1}"""))
        server.enqueue(MockResponse().setResponseCode(403))
        val e = runCatching { controller(device(token = "old")).send(RemoteKey.HOME) }.exceptionOrNull()
        assertEquals(TvException.Kind.NOT_PAIRED, (e as TvException).kind)
    }

    @Test fun `power turns an active TV off`() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":[{"status":"active"}],"id":1}"""))
        server.enqueue(MockResponse().setBody("""{"result":[],"id":2}"""))
        controller(device(psk = "0000")).send(RemoteKey.POWER)
        server.takeRequest()
        val off = server.takeRequest().body.readUtf8()
        assertTrue(off.contains("setPowerStatus") && off.contains("false"))
    }

    @Test fun `refresh renews the PIN cookie while it still works`() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":[],"id":1}""").addHeader("Set-Cookie", "auth=fresh; Path=/sony/"))
        val renewed = controller(device(token = "old")).refreshCredentials()
        assertEquals("fresh", renewed?.authToken)
        assertEquals("auth=old", server.takeRequest().getHeader("Cookie"))
    }
}
