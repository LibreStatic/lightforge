package com.librestatic.lightforge.feature.cast

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun ip(text: String) = InetAddress.getByName(text)

class WifiAddressPickerTest {
    @Test
    fun noLinksMeansWifiOff() {
        assertEquals(WifiState.Off, WifiAddressPicker.pick(emptyList()))
    }

    @Test
    fun linkWithoutAddressIsStillOff() {
        assertEquals(WifiState.Off, WifiAddressPicker.pick(listOf(WifiLink("wlan0", emptyList()))))
    }

    @Test
    fun picksTheSiteLocalIpv4() {
        val state = WifiAddressPicker.pick(listOf(WifiLink("wlan0", listOf(ip("fe80::1"), ip("169.254.3.4"), ip("192.168.1.20")))))
        assertTrue(state is WifiState.Connected)
        state as WifiState.Connected
        assertEquals("192.168.1.20", state.address.hostAddress)
        assertEquals("wlan0", state.interfaceName)
    }

    @Test
    fun ignoresIpv6LoopbackAndLinkLocalOnly() {
        assertEquals(WifiState.Off, WifiAddressPicker.pick(listOf(WifiLink("wlan0", listOf(ip("fe80::1"), ip("127.0.0.1"), ip("169.254.1.1"))))))
    }

    @Test
    fun prefersSiteLocalOverPublic() {
        val state = WifiAddressPicker.pick(
            listOf(WifiLink("wlan0", listOf(ip("100.64.0.5"))), WifiLink("wlan1", listOf(ip("10.0.0.7")))),
        ) as WifiState.Connected
        assertEquals("10.0.0.7", state.address.hostAddress)
        assertTrue(state.address is Inet4Address)
    }
}

class DeviceListTest {
    private fun device(udn: String, name: String = "TV") = RendererDevice(
        name, udn, null, null, "http://192.168.1.5:80/desc.xml",
        ServiceEndpoint("urn:schemas-upnp-org:service:AVTransport:1", "http://192.168.1.5/ctl", null), null,
    )

    @Test
    fun addsOnceAndRefreshes() {
        val list = DeviceList()
        assertTrue(list.add(device("uuid:A")))
        assertFalse(list.add(device("uuid:A")))
        assertTrue(list.add(device("uuid:A", "Renamed")))
        assertEquals(listOf("Renamed"), list.devices.map { it.friendlyName })
    }

    @Test
    fun byebyeRemovesByUdn() {
        val list = DeviceList()
        list.add(device("uuid:A"))
        assertFalse(list.remove("uuid:other::upnp:rootdevice"))
        assertTrue(list.remove("uuid:a::urn:schemas-upnp-org:device:MediaRenderer:1"))
        assertTrue(list.devices.isEmpty())
    }

    @Test
    fun onlyLanHttpLocationsAreFetched() {
        assertTrue(DeviceList.isLanLocation("http://192.168.1.5:49152/desc.xml"))
        assertTrue(DeviceList.isLanLocation("http://10.0.0.2/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://8.8.8.8/d.xml"))
        assertFalse(DeviceList.isLanLocation("https://192.168.1.5/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://evil.example.com/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://127.0.0.1/d.xml"))
        assertFalse(DeviceList.isLanLocation("file:///etc/passwd"))
        assertFalse(DeviceList.isLanLocation("not a url"))
    }
}

class CastQueuePlanTest {
    private fun item(id: String, kind: CastKind = CastKind.Image, private: Boolean = false) =
        CastItem(id, id, kind, object : CastSource {
            override val mimeType = "image/jpeg"
            override val length: Long? = null
            override fun openStream(offset: Long, length: Long?) = java.io.ByteArrayInputStream(ByteArray(0))
        }, isPrivate = private)

    @Test
    fun startIndexIsRecomputedAfterDroppingPrivateItems() {
        val plan = CastQueuePlan.build(listOf(item("a", private = true), item("b"), item("c")), currentId = "c")
        assertEquals(listOf("b", "c"), plan.items.map { it.id })
        assertEquals(1, plan.startIndex)
        assertEquals(1, plan.skippedPrivate)
    }

    @Test
    fun privateCurrentItemIsNeverCastAndStartsAtTheNextOne() {
        val plan = CastQueuePlan.build(listOf(item("a"), item("b", private = true), item("c")), currentId = "b")
        assertEquals(listOf("a", "c"), plan.items.map { it.id })
        assertEquals(1, plan.startIndex)
    }

    @Test
    fun slideshowKeepsOnlyPhotosAndStartsAtTheNextPhotoWhenOnAVideo() {
        val all = listOf(item("a"), item("v", CastKind.Video), item("c"), item("d"))
        val plan = CastQueuePlan.build(all, currentId = "v", photosOnly = true)
        assertEquals(listOf("a", "c", "d"), plan.items.map { it.id })
        assertEquals(1, plan.startIndex)
    }

    @Test
    fun missingCurrentStartsAtTheBeginning() {
        val plan = CastQueuePlan.build(listOf(item("a"), item("b")), currentId = "zzz")
        assertEquals(0, plan.startIndex)
    }

    @Test
    fun allPrivateGivesAnEmptyQueue() {
        val plan = CastQueuePlan.build(listOf(item("a", private = true)), currentId = "a")
        assertTrue(plan.items.isEmpty())
        assertEquals(1, plan.skippedPrivate)
    }
}

class CastUiReducerTest {
    private val searching = DiscoveryInputs(true, WifiState.Connected(ip("192.168.1.2") as Inet4Address, "wlan0"), true, emptyList(), false)
    private val video = CastItem(
        "v", "Holiday", CastKind.Video,
        object : CastSource {
            override val mimeType = "video/mp4"
            override val length: Long? = null
            override fun openStream(offset: Long, length: Long?) = java.io.ByteArrayInputStream(ByteArray(0))
        },
        durationMs = 60_000,
    )
    private val photo = video.copy(id = "p", title = "Beach", kind = CastKind.Image, durationMs = null)

    private fun session(state: CastState, item: CastItem = video, slideshow: Boolean = false, running: Boolean = false) =
        SessionInputs("Living room", state, QueueState(listOf(item, photo), 0), slideshow, running)

    @Test
    fun closedSheetWithoutSessionIsIdle() {
        assertEquals(CastUiState.Idle, CastUiReducer.reduce(searching.copy(searching = false), null))
    }

    @Test
    fun wifiOffWinsOverEverythingWhileSearching() {
        assertEquals(CastUiState.WifiOff, CastUiReducer.reduce(searching.copy(wifi = WifiState.Off), null))
    }

    @Test
    fun deniedLocalNetworkAsksForPermission() {
        assertEquals(CastUiState.PermissionNeeded, CastUiReducer.reduce(searching.copy(localNetworkGranted = false), null))
    }

    @Test
    fun searchingListsDevicesAndOnlyTimesOutWhenEmpty() {
        assertEquals(CastUiState.Searching(emptyList(), false), CastUiReducer.reduce(searching, null))
        assertEquals(CastUiState.Searching(emptyList(), true), CastUiReducer.reduce(searching.copy(timedOut = true), null))
        val device = RendererDevice("TV", "uuid:1", null, null, "http://10.0.0.2/d", ServiceEndpoint("t", "http://10.0.0.2/c", null), null)
        val withDevice = CastUiReducer.reduce(searching.copy(devices = listOf(device), timedOut = true), null)
        assertEquals(CastUiState.Searching(listOf(device), false), withDevice)
    }

    @Test
    fun connectingShowsPreparing() {
        val ui = CastUiReducer.reduce(searching.copy(searching = false), session(CastState.Connecting)) as CastUiState.Casting
        assertTrue(ui.preparing)
        assertFalse(ui.playing)
        assertEquals("Holiday", ui.title)
        assertEquals(2, ui.count)
    }

    @Test
    fun castingVideoCarriesPlayback() {
        val state = CastState.Casting("Holiday", true, 5_000, 60_000, 30)
        val ui = CastUiReducer.reduce(searching, session(state)) as CastUiState.Casting
        assertFalse(ui.preparing)
        assertTrue(ui.playing)
        assertEquals(5_000, ui.positionMs)
        assertEquals(30, ui.volume)
        assertTrue(ui.hasNext)
        assertFalse(ui.hasPrevious)
    }

    @Test
    fun slideshowPlayingFollowsTheTimerNotTheRenderer() {
        val state = CastState.Casting("Beach", false, 0, 0, null)
        val sessionPhoto = session(state, photo, slideshow = true, running = false)
        assertFalse((CastUiReducer.reduce(searching, sessionPhoto) as CastUiState.Casting).playing)
        assertTrue((CastUiReducer.reduce(searching, sessionPhoto.copy(slideshowRunning = true)) as CastUiState.Casting).playing)
    }

    @Test
    fun errorSurvivesAndKeepsTheDeviceName() {
        val ui = CastUiReducer.reduce(searching, session(CastState.Error(CastErrorReason.UnsupportedFormat, "714")))
        assertEquals(CastUiState.Error(CastErrorReason.UnsupportedFormat, "714", "Living room"), ui)
    }

    @Test
    fun endedSessionFallsBackToDiscovery() {
        assertEquals(CastUiState.Idle, CastUiReducer.reduce(searching.copy(searching = false), session(CastState.Ended)))
        assertTrue(CastUiReducer.reduce(searching, session(CastState.Ended)) is CastUiState.Searching)
    }
}

class CastMiscTest {
    @Test
    fun formatsTimes() {
        assertEquals("0:00", formatCastTime(-5))
        assertEquals("1:05", formatCastTime(65_000))
        assertEquals("1:02:03", formatCastTime(3_723_000))
    }

    @Test
    fun localNetworkPermissionOnlyOnApi37Targets() {
        assertFalse(CastLocalNetwork.isRequired(36, 37))
        assertFalse(CastLocalNetwork.isRequired(37, 36))
        assertTrue(CastLocalNetwork.isRequired(37, 37))
    }

    @Test
    fun everyErrorReasonHasAMessage() {
        CastErrorReason.entries.forEach { castErrorMessageRes(it) }
    }
}
