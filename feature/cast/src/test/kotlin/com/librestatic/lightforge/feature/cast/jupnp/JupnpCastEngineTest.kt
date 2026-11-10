package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.io.IOException
import java.lang.reflect.Proxy
import java.net.Inet4Address
import java.net.InetAddress
import org.jupnp.UpnpService
import org.jupnp.UpnpServiceConfiguration
import org.jupnp.controlpoint.ControlPoint
import org.jupnp.model.meta.RemoteDevice
import org.jupnp.registry.Registry
import org.jupnp.registry.RegistryListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JupnpCastEngineTest {
    private val phone = InetAddress.getByName("192.168.1.20") as Inet4Address
    private val wifi = WifiState.Connected(phone, "wlan0", null, 24)

    /** A service whose registry and control point are inert proxies that record what the engine asks of them. */
    private class Fixture {
        val listeners = ArrayList<RegistryListener>()
        val removed = ArrayList<RemoteDevice>()
        var searches = 0
        var shutdowns = 0
        var started = 0

        val registry: Registry = proxy(Registry::class.java) { name, args ->
            when (name) {
                "addListener" -> { listeners.add(args!![0] as RegistryListener); null }
                "removeListener" -> { listeners.remove(args!![0]); null }
                "getRemoteDevices" -> emptyList<RemoteDevice>()
                "removeDevice" -> { (args!![0] as? RemoteDevice)?.let(removed::add); true }
                else -> null
            }
        }
        val controlPoint: ControlPoint = proxy(ControlPoint::class.java) { name, _ ->
            if (name == "search") searches++
            null
        }
        val service: UpnpService = proxy(UpnpService::class.java) { name, _ ->
            when (name) {
                "getRegistry" -> registry
                "getControlPoint" -> controlPoint
                "shutdown" -> { shutdowns++; null }
                else -> null
            }
        }

        fun factory(): (UpnpServiceConfiguration) -> UpnpService = { started++; service }

        val listener get() = listeners.single()

        @Suppress("UNCHECKED_CAST")
        companion object {
            fun <T> proxy(type: Class<T>, handler: (String, Array<Any?>?) -> Any?): T =
                Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> handler(method.name, args) } as T
        }
    }

    private fun engine(fixture: Fixture) = JupnpCastEngine(wifi, CastUpnpConfiguration(wifi), serviceFactory = fixture.factory())

    @Test fun listsAnAdmittedRendererWithItsEndpoints() {
        val f = Fixture()
        val engine = engine(f)
        engine.start()
        assertEquals(1, f.searches)
        f.listener.remoteDeviceAdded(f.registry, RemoteDevices.device())
        val device = engine.devices.value.single()
        assertEquals("Living Room TV", device.friendlyName)
        assertEquals("uuid:1234", device.udn)
        assertEquals("Acme", device.manufacturer)
        assertEquals("X1", device.modelName)
        assertEquals("http://192.168.1.50:8080/d.xml", device.location)
        assertEquals("http://192.168.1.50:8080/AVT/control", device.avTransport.controlUrl)
        assertEquals("http://192.168.1.50:8080/RC/control", device.renderingControl!!.controlUrl)
        assertNotNull(engine.control(device))
        engine.close()
    }

    @Test fun removesAndForgetsRejectedRenderers() {
        val f = Fixture()
        val engine = engine(f)
        engine.start()
        val evil = RemoteDevices.device(urlBase = "<URLBase>http://192.168.1.99/</URLBase>")
        f.listener.remoteDeviceAdded(f.registry, evil)
        assertTrue(engine.devices.value.isEmpty())
        assertEquals(listOf(evil), f.removed)
        engine.close()
    }

    @Test fun rememberedRefusalsKeepTheNextAnnouncementFromRefetching() {
        val f = Fixture()
        val config = CastUpnpConfiguration(wifi)
        val engine = JupnpCastEngine(wifi, config, serviceFactory = f.factory())
        engine.start()
        val evil = RemoteDevices.device(urlBase = "<URLBase>http://192.168.1.99/</URLBase>")
        f.listener.remoteDeviceAdded(f.registry, evil)
        // The device is gone from the registry, so discovery has to drop its announcements for a while.
        assertTrue(config.rejected.isRejected("http://192.168.1.50:8080/d.xml"))
        engine.close()
    }

    @Test fun searchingAgainAsksTheNetworkAgain() {
        val f = Fixture()
        val engine = engine(f)
        engine.start()
        engine.search()
        assertEquals(2, f.searches)
        engine.close()
    }

    @Test fun capsTheListAt64Renderers() {
        val f = Fixture()
        val engine = engine(f)
        engine.start()
        for (i in 1..70) {
            f.listener.remoteDeviceAdded(
                f.registry,
                RemoteDevices.device(descriptor = "http://192.168.1.${100 + i}/d.xml", udn = "uuid:dev-$i", name = "TV $i"),
            )
        }
        assertEquals(RendererAdmission.MAX_DEVICES, engine.devices.value.size)
        assertEquals(6, f.removed.size)
        engine.close()
    }

    @Test fun byebyeRemovesTheRenderer() {
        val f = Fixture()
        val engine = engine(f)
        engine.start()
        val device = RemoteDevices.device()
        f.listener.remoteDeviceAdded(f.registry, device)
        assertEquals(1, engine.devices.value.size)
        f.listener.remoteDeviceRemoved(f.registry, device)
        assertTrue(engine.devices.value.isEmpty())
        try {
            engine.control(com.librestatic.lightforge.feature.cast.RendererDevice("x", "uuid:1234", null, null, "l",
                com.librestatic.lightforge.feature.cast.ServiceEndpoint("t", "c", null), null))
            fail()
        } catch (_: IOException) {
        }
        engine.close()
    }

    @Test fun closeShutsTheServiceDownOnce() {
        val f = Fixture()
        val engine = engine(f)
        engine.start()
        f.listener.remoteDeviceAdded(f.registry, RemoteDevices.device())
        engine.close()
        engine.close()
        assertEquals(1, f.shutdowns)
        assertTrue(engine.devices.value.isEmpty())
    }

    @Test fun startFailuresSurfaceAsIoOrSecurityExceptions() {
        val io = JupnpCastEngine(wifi, CastUpnpConfiguration(wifi), serviceFactory = { throw RuntimeException("no network", java.net.SocketException("x")) })
        try {
            io.start()
            fail()
        } catch (_: IOException) {
        }
        val denied = JupnpCastEngine(wifi, CastUpnpConfiguration(wifi), serviceFactory = { throw RuntimeException("boom", SecurityException("local network")) })
        try {
            denied.start()
            fail()
        } catch (_: SecurityException) {
        }
    }
}
