package com.librestatic.lightforge.feature.cast

data class ServiceEndpoint(val serviceType: String, val controlUrl: String, val eventSubUrl: String?)

/** A renderer as the Cast sheet and the session see it; jUPnP's own device model stays inside [JupnpCastEngine]. */
data class RendererDevice(
    val friendlyName: String,
    val udn: String,
    val manufacturer: String?,
    val modelName: String?,
    val location: String,
    val avTransport: ServiceEndpoint,
    val renderingControl: ServiceEndpoint?,
)
