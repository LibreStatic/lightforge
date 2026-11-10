package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.DlnaException
import org.jupnp.model.action.ActionException
import org.jupnp.model.action.ActionInvocation
import org.jupnp.model.message.UpnpResponse
import org.jupnp.model.types.ErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JupnpRendererControlTest {
    private fun invocationWith(failure: ActionException?): ActionInvocation<*>? =
        failure?.let { ActionInvocation<org.jupnp.model.meta.Service<*, *>>(it) }

    @Test fun noResponseIsANetworkError() {
        val e = JupnpRendererControl.mapFailure(invocationWith(ActionException(ErrorCode.ACTION_FAILED, "no response")), null, "Connection error")
        assertTrue(e is DlnaException.Network)
    }

    @Test fun soapFaultKeepsItsUpnpErrorCode() {
        val e = JupnpRendererControl.mapFailure(
            invocationWith(ActionException(714, "Illegal MIME-type")),
            UpnpResponse(500, "Internal Server Error"),
            "failed",
        ) as DlnaException.Fault
        assertEquals(714, e.errorCode)
        assertEquals(500, e.httpStatus)
    }

    @Test fun otherHttpErrorsAreFaultsWithoutACode() {
        val e = JupnpRendererControl.mapFailure(null, UpnpResponse(404, "Not Found"), null) as DlnaException.Fault
        assertNull(e.errorCode)
        assertEquals(404, e.httpStatus)
    }

    @Test fun anUnreadableSuccessfulResponseIsAProtocolError() {
        val e = JupnpRendererControl.mapFailure(
            invocationWith(ActionException(ErrorCode.ACTION_FAILED, "bad xml")), UpnpResponse(200, "OK"), "bad xml",
        )
        assertTrue(e is DlnaException.Protocol)
    }
}
