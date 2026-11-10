package com.librestatic.lightforge.feature.cast.jupnp

import java.net.InetAddress
import org.jupnp.transport.Router
import org.jupnp.transport.spi.StreamServer
import org.jupnp.transport.spi.StreamServerConfiguration

/**
 * jUPnP insists on a stream server, but this control point never subscribes to events (state is polled), so
 * nothing listens on a TCP port. The cast media server is the only listener the feature opens.
 */
internal class NoopStreamServer : StreamServer<StreamServerConfiguration> {
    private val configuration = object : StreamServerConfiguration {
        override fun getListenPort(): Int = 0
    }

    override fun init(bindAddress: InetAddress, router: Router) = Unit
    override fun getPort(): Int = 0
    override fun stop() = Unit
    override fun getConfiguration(): StreamServerConfiguration = configuration
    override fun run() = Unit
}
