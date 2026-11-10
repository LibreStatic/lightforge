package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.DlnaException
import com.librestatic.lightforge.feature.cast.DlnaTime
import com.librestatic.lightforge.feature.cast.PositionInfo
import com.librestatic.lightforge.feature.cast.RendererControl
import com.librestatic.lightforge.feature.cast.TransportInfo
import java.io.IOException
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jupnp.controlpoint.ActionCallback
import org.jupnp.model.action.ActionInvocation
import org.jupnp.model.message.UpnpResponse
import org.jupnp.model.meta.Service
import org.jupnp.support.avtransport.callback.GetPositionInfo
import org.jupnp.support.avtransport.callback.GetTransportInfo
import org.jupnp.support.avtransport.callback.Pause
import org.jupnp.support.avtransport.callback.Play
import org.jupnp.support.avtransport.callback.Seek
import org.jupnp.support.avtransport.callback.SetAVTransportURI
import org.jupnp.support.avtransport.callback.Stop
import org.jupnp.support.renderingcontrol.callback.GetVolume
import org.jupnp.support.renderingcontrol.callback.SetVolume

/** Runs a jUPnP action callback; the control point is the real implementation. */
internal fun interface ActionRunner {
    fun run(callback: ActionCallback): Future<*>
}

/** Drives one renderer through jUPnP's AVTransport/RenderingControl action callbacks as suspend functions. */
internal class JupnpRendererControl(
    private val runner: ActionRunner,
    private val avTransport: Service<*, *>,
    private val renderingControl: Service<*, *>?,
    private val callTimeoutMs: Long = CALL_TIMEOUT_MS,
) : RendererControl {
    override suspend fun setAvTransportUri(uri: String, metadata: String) = call<Unit> { cont ->
        object : SetAVTransportURI(avTransport, uri, metadata) {
            override fun success(invocation: ActionInvocation<*>) = cont.finish(Unit)
            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun play() = call<Unit> { cont ->
        object : Play(avTransport) {
            override fun success(invocation: ActionInvocation<*>) = cont.finish(Unit)
            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun pause() = call<Unit> { cont ->
        object : Pause(avTransport) {
            override fun success(invocation: ActionInvocation<*>) = cont.finish(Unit)
            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun stop() = call<Unit> { cont ->
        object : Stop(avTransport) {
            override fun success(invocation: ActionInvocation<*>) = cont.finish(Unit)
            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun seek(positionMs: Long) = call<Unit> { cont ->
        object : Seek(avTransport, DlnaTime.format(positionMs)) {
            override fun success(invocation: ActionInvocation<*>) = cont.finish(Unit)
            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun getPositionInfo(): PositionInfo = call { cont ->
        object : GetPositionInfo(avTransport) {
            // jUPnP builds PositionInfo here without a guard; a malformed answer must fail the call, not strand it.
            override fun success(invocation: ActionInvocation<*>) {
                try {
                    super.success(invocation)
                } catch (e: Exception) {
                    cont.malformed(e)
                }
            }

            override fun received(invocation: ActionInvocation<*>?, info: org.jupnp.support.model.PositionInfo) =
                cont.finish(
                    PositionInfo(
                        trackUri = info.trackURI?.takeIf { it.isNotEmpty() },
                        durationMs = DlnaTime.parse(info.trackDuration),
                        positionMs = DlnaTime.parse(info.relTime),
                    ),
                )

            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun getTransportInfo(): TransportInfo = call { cont ->
        object : GetTransportInfo(avTransport) {
            override fun success(invocation: ActionInvocation<*>) {
                try {
                    super.success(invocation)
                } catch (e: Exception) {
                    cont.malformed(e)
                }
            }

            override fun received(invocation: ActionInvocation<*>?, info: org.jupnp.support.model.TransportInfo) =
                cont.finish(
                    TransportInfo(
                        state = info.currentTransportState.value.uppercase(java.util.Locale.ROOT),
                        status = info.currentTransportStatus?.value,
                    ),
                )

            override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                cont.fail(invocation, operation, defaultMsg)
        }
    }

    override suspend fun setVolume(percent: Int) {
        val rc = renderingControl ?: throw DlnaException.Protocol("Renderer has no RenderingControl service")
        call<Unit> { cont ->
            object : SetVolume(rc, percent.coerceIn(0, 100).toLong()) {
                override fun success(invocation: ActionInvocation<*>) = cont.finish(Unit)
                override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                    cont.fail(invocation, operation, defaultMsg)
            }
        }
    }

    override suspend fun getVolume(): Int {
        val rc = renderingControl ?: throw DlnaException.Protocol("Renderer has no RenderingControl service")
        return call { cont ->
            object : GetVolume(rc) {
                override fun received(invocation: ActionInvocation<*>?, currentVolume: Int) = cont.finish(currentVolume)
                override fun failure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMsg: String?) =
                    cont.fail(invocation, operation, defaultMsg)
            }
        }
    }

    private suspend fun <T> call(build: (CancellableContinuation<T>) -> ActionCallback): T = try {
        withTimeout(callTimeoutMs) {
            suspendCancellableCoroutine { cont ->
                val future = try {
                    runner.run(build(cont))
                } catch (e: RejectedExecutionException) {
                    throw DlnaException.Network(IOException("Too many renderer commands in flight", e))
                }
                cont.invokeOnCancellation { future.cancel(true) }
            }
        }
    } catch (e: TimeoutCancellationException) {
        // A CancellationException would be swallowed by callers as "the caller gave up"; this is a failure.
        throw DlnaException.Network(IOException("The renderer did not answer in time", e))
    }

    private fun <T> CancellableContinuation<T>.malformed(cause: Exception) {
        if (isActive) resumeWithException(DlnaException.Protocol("Malformed renderer response: ${cause.message}"))
    }

    private fun <T> CancellableContinuation<T>.finish(value: T) {
        if (isActive) resume(value)
    }

    private fun <T> CancellableContinuation<T>.fail(invocation: ActionInvocation<*>?, operation: UpnpResponse?, message: String?) {
        if (isActive) resumeWithException(mapFailure(invocation, operation, message))
    }

    companion object {
        /** jUPnP times a single request out after 10 s; a whole action never legitimately takes longer than this. */
        const val CALL_TIMEOUT_MS = 20_000L

        /**
         * jUPnP reports a missing response as a null [operation], a SOAP fault or other HTTP error as a failed
         * one, and a response it could not make sense of as a successful one with a failure on the invocation.
         */
        fun mapFailure(invocation: ActionInvocation<*>?, operation: UpnpResponse?, defaultMessage: String?): DlnaException {
            val failure = invocation?.failure
            val message = defaultMessage ?: failure?.message
            return when {
                operation == null -> DlnaException.Network(IOException(message ?: "No response from the renderer"))
                operation.isFailed && operation.statusCode == 500 && failure != null ->
                    DlnaException.Fault(failure.errorCode, failure.message ?: message, operation.statusCode)
                operation.isFailed -> DlnaException.Fault(null, "HTTP ${operation.statusCode}", operation.statusCode)
                else -> DlnaException.Protocol(message ?: "Unexpected renderer response")
            }
        }
    }
}

/** Stands in when the chosen renderer vanished before the session started, so the session reports it as unreachable. */
internal class UnavailableRendererControl(private val cause: Throwable) : RendererControl {
    private fun unavailable(): Nothing = throw DlnaException.Network(cause)

    override suspend fun setAvTransportUri(uri: String, metadata: String) = unavailable()
    override suspend fun play() = unavailable()
    override suspend fun pause() = unavailable()
    override suspend fun stop() = unavailable()
    override suspend fun seek(positionMs: Long) = unavailable()
    override suspend fun getPositionInfo(): PositionInfo = unavailable()
    override suspend fun getTransportInfo(): TransportInfo = unavailable()
    override suspend fun setVolume(percent: Int) = unavailable()
    override suspend fun getVolume(): Int = unavailable()
}
