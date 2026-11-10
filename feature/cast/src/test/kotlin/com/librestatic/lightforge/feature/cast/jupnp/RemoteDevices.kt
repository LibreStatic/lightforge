package com.librestatic.lightforge.feature.cast.jupnp

import java.net.InetAddress
import java.net.URL
import org.jupnp.binding.xml.RecoveringUDA10DeviceDescriptorBinderImpl
import org.jupnp.model.meta.RemoteDevice
import org.jupnp.model.meta.RemoteDeviceIdentity
import org.jupnp.model.types.UDN

/** Builds real jUPnP remote devices from description XML, the way the registry would after a fetch. */
internal object RemoteDevices {
    fun services(avControl: String = "/AVT/control", avEvent: String? = "/AVT/event", rcControl: String? = "/RC/control"): String =
        "<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>" +
            "<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><SCPDURL>/AVT/scpd.xml</SCPDURL>" +
            "<controlURL>$avControl</controlURL>" + (avEvent?.let { "<eventSubURL>$it</eventSubURL>" } ?: "<eventSubURL></eventSubURL>") +
            "</service>" +
            (rcControl?.let {
                "<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>" +
                    "<serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId><SCPDURL>/RC/scpd.xml</SCPDURL>" +
                    "<controlURL>$it</controlURL><eventSubURL>/RC/event</eventSubURL></service>"
            } ?: "")

    fun xml(udn: String = "uuid:1234", urlBase: String = "", services: String = services(), name: String = "Living Room TV") =
        """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>$urlBase
<device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>$name</friendlyName>
<manufacturer>Acme</manufacturer><modelName>X1</modelName><UDN>$udn</UDN>
<serviceList>$services</serviceList></device></root>"""

    fun device(
        descriptor: String = "http://192.168.1.50:8080/d.xml",
        discoveredOn: String? = "192.168.1.20",
        udn: String = "uuid:1234",
        urlBase: String = "",
        services: String = services(),
        name: String = "Living Room TV",
    ): RemoteDevice {
        val identity = RemoteDeviceIdentity(
            UDN.valueOf(udn), 1800, URL(descriptor), null, discoveredOn?.let { InetAddress.getByName(it) },
        )
        return RecoveringUDA10DeviceDescriptorBinderImpl().describe(RemoteDevice(identity), xml(udn, urlBase, services, name))
    }
}
