package com.librestatic.lightforge.feature.cast.jupnp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.librestatic.lightforge.feature.cast.DescriptorGuard
import com.librestatic.lightforge.feature.cast.WifiState
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Proxy
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.jupnp.UpnpService
import org.jupnp.UpnpServiceConfiguration
import org.jupnp.controlpoint.ControlPoint
import org.jupnp.controlpoint.ControlPointImpl
import org.jupnp.model.message.StreamRequestMessage
import org.jupnp.model.meta.RemoteDevice
import org.jupnp.model.meta.RemoteDeviceIdentity
import org.jupnp.model.types.UDAServiceType
import org.jupnp.model.types.UDN
import org.jupnp.protocol.ProtocolFactory
import org.jupnp.protocol.ProtocolFactoryImpl
import org.jupnp.protocol.RetrieveRemoteDescriptors
import org.jupnp.registry.Registry
import org.jupnp.transport.Router

/**
 * Reads a Samsung TV's description with Android's own XML parser, which refuses settings the desktop one accepts:
 * the JVM tests passed while no TV was ever listed on a phone. A fake TV answers on loopback; discovery is not covered.
 */
@RunWith(AndroidJUnit4::class)
class TvDescriptionDeviceTest {
    private val phone = InetAddress.getByName("127.0.0.1") as Inet4Address
    private val wifi = WifiState.Connected(phone, "lo", null, 8)
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.2"))
    private val added = AtomicReference<RemoteDevice?>()
    private lateinit var config: CastUpnpConfiguration
    private lateinit var upnp: UpnpService

    @Before fun setUp() {
        Thread {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { socket.use { answer(it.getInputStream(), it.getOutputStream()) } }
            }
        }.apply { isDaemon = true }.start()
        config = CastUpnpConfiguration(wifi)
        val client = config.createStreamClient()
        val router = proxy(Router::class.java) { name, args ->
            if (name == "send" && args!![0] is StreamRequestMessage) client.sendRequest(args[0] as StreamRequestMessage) else null
        }
        val registry = proxy(Registry::class.java) { name, args ->
            when (name) {
                "addDevice" -> { added.set(args!![0] as RemoteDevice); null }
                "notifyDiscoveryStart" -> true
                else -> null
            }
        }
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
    }

    @After fun tearDown() {
        server.close()
        config.shutdown()
    }

    @Test fun theGuardAcceptsTheDescription() {
        DescriptorGuard.inspect(DESCRIPTION, "http://192.168.1.30:9197/dmr")
    }

    @Test fun theTvIsDescribedAdmittedAndAnswersCommands() = runBlocking {
        val location = URL("http://127.0.0.2:${server.localPort}/dmr")
        val identity = RemoteDeviceIdentity(UDN(UUID), 1800, location, null, phone)
        RetrieveRemoteDescriptors(upnp, RemoteDevice(identity)).run()
        val tv = added.get()
        assertNotNull("The TV's description was refused", tv)
        assertEquals("[TV] Samsung 7 Series (50)", tv!!.details.friendlyName)
        assertEquals(Admission.Accepted, RendererAdmission(wifi).check(RendererAdmission.candidateOf(tv), 0, false))

        val control = JupnpRendererControl(
            ActionRunner { upnp.controlPoint.execute(it) },
            tv.findServices(UDAServiceType("AVTransport", 1)).single(),
            tv.findServices(UDAServiceType("RenderingControl", 1)).single(),
        )
        control.setAvTransportUri("http://127.0.0.1:9/video.mp4", "<DIDL-Lite/>")
        control.play()
        assertEquals("PLAYING", control.getTransportInfo().state)
        assertEquals(90_000L, control.getPositionInfo().positionMs)
        assertEquals(12, control.getVolume())
    }

    private fun answer(input: InputStream, out: OutputStream) {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
        val lines = head.lines()
        fun header(name: String) = lines.firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()
        repeat(header("Content-Length")?.toInt() ?: 0) { input.read() }
        val action = header("SOAPACTION")?.trim('"')?.substringAfter('#')
        val body = when {
            action != null -> reply(action, if ("RenderingControl" in lines[0]) "RenderingControl" else "AVTransport")
            "/dmr" in lines[0] -> DESCRIPTION
            "/AVTransport_1.xml" in lines[0] -> scpd(AV_ACTIONS)
            "/RenderingControl_1.xml" in lines[0] -> scpd(RC_ACTIONS)
            else -> scpd(emptyMap())
        }.toByteArray()
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body)
        out.flush()
    }

    private fun reply(action: String, service: String): String {
        val inner = when (action) {
            "GetTransportInfo" -> "<CurrentTransportState>PLAYING</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>"
            "GetPositionInfo" -> "<Track>1</Track><TrackDuration>0:03:00</TrackDuration><TrackMetaData></TrackMetaData><TrackURI>http://h/x</TrackURI>" +
                "<RelTime>0:01:30</RelTime><AbsTime>NOT_IMPLEMENTED</AbsTime><RelCount>0</RelCount><AbsCount>0</AbsCount>"
            "GetVolume" -> "<CurrentVolume>12</CurrentVolume>"
            else -> ""
        }
        return "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:${action}Response xmlns:u=\"urn:schemas-upnp-org:service:$service:1\">$inner</u:${action}Response></s:Body></s:Envelope>"
    }

    /** Argument lists are "name:type" with a leading ">" for the ones the TV returns. */
    private fun scpd(actions: Map<String, String>): String {
        val variables = LinkedHashMap<String, String>()
        val list = actions.entries.joinToString("") { (name, args) ->
            "<action><name>$name</name><argumentList>" + args.split(' ').joinToString("") { arg ->
                val (argument, type) = arg.removePrefix(">").split(':')
                variables[argument] = type
                "<argument><name>$argument</name><direction>${if (arg.startsWith(">")) "out" else "in"}</direction>" +
                    "<relatedStateVariable>$argument</relatedStateVariable></argument>"
            } + "</argumentList></action>"
        }
        if (variables.isEmpty()) variables["Unused"] = "string"
        return "<?xml version=\"1.0\"?><scpd xmlns=\"urn:schemas-upnp-org:service-1-0\"><specVersion><major>1</major><minor>0</minor></specVersion>" +
            "<actionList>$list</actionList><serviceStateTable>" + variables.entries.joinToString("") { (name, type) ->
                "<stateVariable sendEvents=\"no\"><name>$name</name><dataType>$type</dataType></stateVariable>"
            } + "</serviceStateTable></scpd>"
    }

    private fun <T> proxy(type: Class<T>, handler: (String, Array<Any?>?) -> Any?): T {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, a -> handler(m.name, a) } as T
    }

    private companion object {
        const val UUID = "00000000-0000-4000-8000-000000000001"
        val AV_ACTIONS = mapOf(
            "SetAVTransportURI" to "InstanceID:ui4 CurrentURI:string CurrentURIMetaData:string",
            "Play" to "InstanceID:ui4 Speed:string",
            "GetTransportInfo" to "InstanceID:ui4 >CurrentTransportState:string >CurrentTransportStatus:string >CurrentSpeed:string",
            "GetPositionInfo" to "InstanceID:ui4 >Track:ui4 >TrackDuration:string >TrackMetaData:string >TrackURI:string " +
                ">RelTime:string >AbsTime:string >RelCount:i4 >AbsCount:i4",
        )
        val RC_ACTIONS = mapOf("GetVolume" to "InstanceID:ui4 Channel:string >CurrentVolume:ui2")

        /** What a 2020 Samsung TV (Tizen) serves at /dmr, without its serial number and addresses. */
        val DESCRIPTION = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:pnpx="http://schemas.microsoft.com/windows/pnpx/2005/11" xmlns:df="http://schemas.microsoft.com/windows/2008/09/devicefoundation" xmlns:sec="http://www.sec.co.kr/dlna">
              <specVersion><major>1</major><minor>0</minor></specVersion>
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <pnpx:X_compatibleId>MS_DigitalMediaDeviceClass_DMR_V001</pnpx:X_compatibleId>
                <df:X_deviceCategory>Display.TV.LCD Multimedia.DMR</df:X_deviceCategory>
                <dlna:X_DLNADOC xmlns:dlna="urn:schemas-dlna-org:device-1-0">DMR-1.50</dlna:X_DLNADOC>
                <friendlyName>[TV] Samsung 7 Series (50)</friendlyName>
                <manufacturer>Samsung Electronics</manufacturer>
                <manufacturerURL>http://www.samsung.com/sec</manufacturerURL>
                <modelDescription>Samsung TV DMR</modelDescription>
                <modelName>UN50TU7000G</modelName>
                <modelNumber>AllShare1.0</modelNumber>
                <modelURL>http://www.samsung.com/sec</modelURL>
                <UDN>uuid:$UUID</UDN>
                <iconList>
                  <icon><mimetype>image/jpeg</mimetype><width>48</width><height>48</height><depth>24</depth><url>/icon_SML.jpg</url></icon>
                </iconList>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>
                    <controlURL>/upnp/control/RenderingControl1</controlURL>
                    <eventSubURL>/upnp/event/RenderingControl1</eventSubURL>
                    <SCPDURL>/RenderingControl_1.xml</SCPDURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>
                    <serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>
                    <controlURL>/upnp/control/ConnectionManager1</controlURL>
                    <eventSubURL>/upnp/event/ConnectionManager1</eventSubURL>
                    <SCPDURL>/ConnectionManager_1.xml</SCPDURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                    <eventSubURL>/upnp/event/AVTransport1</eventSubURL>
                    <SCPDURL>/AVTransport_1.xml</SCPDURL>
                  </service>
                </serviceList>
                <sec:ProductCap>Tizen,Y2020,WebURIPlayable,NavigateInPause,UHD_SCREEN,vdProductType=TV,OCF=1</sec:ProductCap>
                <pnpx:X_hardwareId>VEN_0105&amp;DEV_VD0001</pnpx:X_hardwareId>
              </device>
            </root>
        """.trimIndent()
    }
}
