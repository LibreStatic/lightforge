package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.CastKind
import com.librestatic.lightforge.feature.cast.DidlLite
import com.librestatic.lightforge.feature.cast.DlnaException
import com.librestatic.lightforge.feature.cast.WifiState
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.lang.reflect.Proxy
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jupnp.UpnpService
import org.jupnp.UpnpServiceConfiguration
import org.jupnp.binding.xml.UDA10ServiceDescriptorBinderImpl
import org.jupnp.controlpoint.ControlPoint
import org.jupnp.controlpoint.ControlPointImpl
import org.jupnp.model.message.StreamRequestMessage
import org.jupnp.model.meta.RemoteDevice
import org.jupnp.model.types.UDAServiceType
import org.jupnp.protocol.ProtocolFactory
import org.jupnp.protocol.ProtocolFactoryImpl
import org.jupnp.registry.Registry
import org.jupnp.transport.Router
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Real jUPnP SOAP processing and action callbacks, driven through [LanStreamClient] against a fake renderer on
 * loopback (the phone is 127.0.0.1/8, the renderer 127.0.0.2). Only multicast discovery is not covered.
 */
class JupnpControlLoopbackTest {
    private val phone = InetAddress.getByName("127.0.0.1") as Inet4Address
    private val wifi = WifiState.Connected(phone, "lo", null, 8)
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.2"))
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()
    @Volatile private var playFault = false
    @Volatile private var transportState = "PLAYING"
    @Volatile private var positionInner: String? = null
    @Volatile private var transportInner: String? = null
    private lateinit var avService: org.jupnp.model.meta.Service<*, *>
    private lateinit var rcService: org.jupnp.model.meta.Service<*, *>
    private lateinit var config: CastUpnpConfiguration
    private lateinit var control: JupnpRendererControl
    private lateinit var upnp: UpnpService

    @Before fun setUp() {
        Thread {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                Thread { runCatching { socket.use { handle(it.getInputStream(), it.getOutputStream()) } } }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        config = CastUpnpConfiguration(wifi)
        val client = config.createStreamClient()
        val router = proxy(Router::class.java) { name, args ->
            if (name == "send" && args!![0] is StreamRequestMessage) client.sendRequest(args[0] as StreamRequestMessage) else null
        }
        val registry = proxy(Registry::class.java) { _, _ -> null }
        upnp = object : UpnpService {
            val factory: ProtocolFactory = ProtocolFactoryImpl(this)
            val cp: ControlPoint = ControlPointImpl(config, factory, registry)
            override fun getConfiguration(): UpnpServiceConfiguration = config
            override fun getControlPoint(): ControlPoint = cp
            override fun getProtocolFactory(): ProtocolFactory = factory
            override fun getRegistry(): Registry = registry
            override fun getRouter(): Router = router
            override fun shutdown() = Unit
            override fun startup() = Unit
        }
        val described = RemoteDevices.device(descriptor = "http://127.0.0.2:${server.localPort}/d.xml", discoveredOn = "127.0.0.1")
        val binder = UDA10ServiceDescriptorBinderImpl()
        val hydrated = described.services.map { raw ->
            binder.describe(raw, scpd(if (raw.serviceType.type == "AVTransport") AV_ACTIONS else RC_ACTIONS))
        }.toTypedArray()
        val device = RemoteDevice(described.identity, described.type, described.details, hydrated)
        avService = device.findServices(UDAServiceType("AVTransport", 1)).single()
        rcService = device.findServices(UDAServiceType("RenderingControl", 1)).single()
        control = JupnpRendererControl(ActionRunner { upnp.controlPoint.execute(it) }, avService, rcService)
    }

    @After fun tearDown() {
        server.close()
        config.shutdown()
    }

    private fun <T> proxy(type: Class<T>, handler: (String, Array<Any?>?) -> Any?): T {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, a -> handler(m.name, a) } as T
    }

    private fun handle(input: InputStream, out: java.io.OutputStream) {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
        val lines = head.toString().split("\r\n")
        val length = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
        val body = ByteArrayOutputStream().also { b -> repeat(length) { b.write(input.read()) } }.toString("UTF-8")
        val action = lines.firstOrNull { it.startsWith("SOAPACTION:", ignoreCase = true) }?.substringAfter('#')?.trim('"', ' ') ?: ""
        requests += action to body
        val service = if (lines[0].contains("/RC/")) "RenderingControl" else "AVTransport"
        val ns = "urn:schemas-upnp-org:service:$service:1"
        val (status, reply) = when {
            action == "Play" && playFault -> 500 to fault(714, "Illegal MIME-type")
            action == "GetPositionInfo" && positionInner != null -> 200 to response(action, ns, positionInner!!)
            action == "GetTransportInfo" && transportInner != null -> 200 to response(action, ns, transportInner!!)
            action == "GetPositionInfo" -> 200 to response(action, ns,
                "<Track>1</Track><TrackDuration>0:03:00</TrackDuration><TrackMetaData></TrackMetaData><TrackURI>http://h/x</TrackURI>" +
                    "<RelTime>0:01:30</RelTime><AbsTime>NOT_IMPLEMENTED</AbsTime><RelCount>0</RelCount><AbsCount>0</AbsCount>")
            action == "GetTransportInfo" -> 200 to response(action, ns,
                "<CurrentTransportState>$transportState</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>")
            action == "GetVolume" -> 200 to response(action, ns, "<CurrentVolume>42</CurrentVolume>")
            else -> 200 to response(action, ns, "")
        }
        val bytes = reply.toByteArray()
        out.write(("HTTP/1.1 $status X\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nContent-Length: ${bytes.size}\r\n\r\n").toByteArray())
        out.write(bytes)
    }

    private fun response(action: String, ns: String, inner: String) =
        "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:${action}Response xmlns:u=\"$ns\">$inner</u:${action}Response></s:Body></s:Envelope>"

    private fun fault(code: Int, description: String) =
        "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><s:Fault><faultcode>s:Client</faultcode>" +
            "<faultstring>UPnPError</faultstring><detail><UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\">" +
            "<errorCode>$code</errorCode><errorDescription>$description</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"

    @Test fun drivesTheFullPlaybackCycle() = runBlocking {
        val didl = DidlLite.build("A & B", "http://127.0.0.1:9/t/video.mp4", "video/mp4", CastKind.Video)
        control.setAvTransportUri("http://127.0.0.1:9/t/video.mp4", didl)
        control.play()
        control.seek(65_000)
        control.setVolume(500)
        control.pause()
        control.stop()
        val setUri = requests.first { it.first == "SetAVTransportURI" }.second
        assertTrue(setUri, setUri.contains("<CurrentURI>http://127.0.0.1:9/t/video.mp4</CurrentURI>"))
        assertTrue(setUri, setUri.contains("&lt;DIDL-Lite"))
        assertTrue(setUri, setUri.contains("DLNA.ORG_OP=01"))
        assertTrue(requests.first { it.first == "Play" }.second.contains("<Speed>1</Speed>"))
        val seek = requests.first { it.first == "Seek" }.second
        assertTrue(seek, seek.contains("REL_TIME") && seek.contains("0:01:05"))
        assertTrue(requests.first { it.first == "SetVolume" }.second.contains("<DesiredVolume>100</DesiredVolume>"))
        assertEquals(listOf("SetAVTransportURI", "Play", "Seek", "SetVolume", "Pause", "Stop"), requests.map { it.first })
    }

    @Test fun readsPositionTransportAndVolume() = runBlocking {
        val position = control.getPositionInfo()
        assertEquals("http://h/x", position.trackUri)
        assertEquals(180_000L, position.durationMs)
        assertEquals(90_000L, position.positionMs)
        val transport = control.getTransportInfo()
        assertEquals("PLAYING", transport.state)
        assertEquals("OK", transport.status)
        transportState = "STOPPED"
        assertEquals("STOPPED", control.getTransportInfo().state)
        assertEquals(42, control.getVolume())
    }

    @Test fun soapFaultsKeepTheirUpnpCode() = runBlocking {
        playFault = true
        try {
            control.play()
            fail("expected fault")
        } catch (e: DlnaException.Fault) {
            assertEquals(714, e.errorCode)
            assertEquals(500, e.httpStatus)
        }
    }

    @Test fun anEmptyTrackFailsThePositionCallInsteadOfStrandingIt() = runBlocking {
        // ui4 valueOf("") is null, and jUPnP's PositionInfo constructor throws on it; the call must still end.
        positionInner = "<Track/><TrackDuration>0:03:00</TrackDuration><TrackMetaData></TrackMetaData><TrackURI>http://h/x</TrackURI>" +
            "<RelTime>0:01:30</RelTime><AbsTime>NOT_IMPLEMENTED</AbsTime><RelCount>0</RelCount><AbsCount>0</AbsCount>"
        try {
            withTimeout(5_000) { control.getPositionInfo() }
            fail("expected a protocol error")
        } catch (_: DlnaException.Protocol) {
        }
    }

    @Test fun aMissingTransportStateEndsTheCallInsteadOfStrandingIt() = runBlocking {
        transportInner = "<CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>"
        try {
            withTimeout(5_000) { control.getTransportInfo() }
            fail("expected a failure")
        } catch (_: DlnaException) {
            // jUPnP may reject the answer itself (a SOAP fault) or hand it to us half-built; either way it ends.
        }
        // The control still works afterwards.
        transportInner = null
        assertEquals("PLAYING", withTimeout(5_000) { control.getTransportInfo() }.state)
    }

    @Test fun aRendererThatNeverAnswersTimesOutAsANetworkError() = runBlocking {
        val silent = JupnpRendererControl(ActionRunner { java.util.concurrent.CompletableFuture<Any>() }, avService, rcService, callTimeoutMs = 200)
        val failure = try {
            withTimeout(5_000) { silent.getTransportInfo() }
            null
        } catch (e: DlnaException.Network) {
            e
        }
        assertTrue("expected a network error, not a cancellation", failure != null)
    }

    @Test fun aFullCommandQueueIsAFailureNotAHang() = runBlocking {
        val full = JupnpRendererControl(ActionRunner { throw java.util.concurrent.RejectedExecutionException("full") }, avService, rcService)
        try {
            withTimeout(5_000) { full.play() }
            fail("expected a network error")
        } catch (_: DlnaException.Network) {
        }
    }

    @Test fun unreachableRendererIsANetworkError() = runBlocking {
        server.close()
        try {
            control.getTransportInfo()
            fail("expected network error")
        } catch (_: DlnaException.Network) {
        }
    }

    private fun scpd(actions: List<Action>): String {
        val variables = actions.flatMap { it.args }.associate { it.name to it.type }
        return "<?xml version=\"1.0\"?><scpd xmlns=\"urn:schemas-upnp-org:service-1-0\"><specVersion><major>1</major><minor>0</minor></specVersion>" +
            "<actionList>" + actions.joinToString("") { a ->
                "<action><name>${a.name}</name><argumentList>" + a.args.joinToString("") { arg ->
                    "<argument><name>${arg.name}</name><direction>${if (arg.out) "out" else "in"}</direction>" +
                        "<relatedStateVariable>${arg.name}</relatedStateVariable></argument>"
                } + "</argumentList></action>"
            } + "</actionList><serviceStateTable>" + variables.entries.joinToString("") { (n, t) ->
                "<stateVariable sendEvents=\"no\"><name>$n</name><dataType>$t</dataType></stateVariable>"
            } + "</serviceStateTable></scpd>"
    }

    private class Arg(val name: String, val type: String, val out: Boolean = false)
    private class Action(val name: String, val args: List<Arg>)

    companion object {
        private val ID = Arg("InstanceID", "ui4")
        private val AV_ACTIONS = listOf(
            Action("SetAVTransportURI", listOf(ID, Arg("CurrentURI", "string"), Arg("CurrentURIMetaData", "string"))),
            Action("Play", listOf(ID, Arg("Speed", "string"))),
            Action("Pause", listOf(ID)),
            Action("Stop", listOf(ID)),
            Action("Seek", listOf(ID, Arg("Unit", "string"), Arg("Target", "string"))),
            Action("GetPositionInfo", listOf(
                ID, Arg("Track", "ui4", true), Arg("TrackDuration", "string", true), Arg("TrackMetaData", "string", true),
                Arg("TrackURI", "string", true), Arg("RelTime", "string", true), Arg("AbsTime", "string", true),
                Arg("RelCount", "i4", true), Arg("AbsCount", "i4", true),
            )),
            Action("GetTransportInfo", listOf(
                ID, Arg("CurrentTransportState", "string", true), Arg("CurrentTransportStatus", "string", true), Arg("CurrentSpeed", "string", true),
            )),
        )
        private val RC_ACTIONS = listOf(
            Action("SetVolume", listOf(ID, Arg("Channel", "string"), Arg("DesiredVolume", "ui2"))),
            Action("GetVolume", listOf(ID, Arg("Channel", "string"), Arg("CurrentVolume", "ui2", true))),
        )
    }
}
