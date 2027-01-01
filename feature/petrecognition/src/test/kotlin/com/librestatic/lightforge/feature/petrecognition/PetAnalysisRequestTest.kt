package com.librestatic.lightforge.feature.petrecognition

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetAnalysisRequestTest {
    /** WorkRequest.Builder.build() throws when expedited work asks for a battery or charging constraint. */
    @Test fun theRequestTheUserStartsIsAcceptedAsExpedited() {
        val spec = PetIdentityAnalysisWorker.request(null, forced = true, expedited = true).workSpec
        assertTrue(spec.expedited)
        assertFalse(spec.constraints.requiresBatteryNotLow())
        assertFalse(spec.constraints.requiresCharging())
    }

    @Test fun theBackgroundRequestStillWaitsForTheBattery() {
        val spec = PetIdentityAnalysisWorker.request(null, forced = false, expedited = false).workSpec
        assertFalse(spec.expedited)
        assertTrue(spec.constraints.requiresBatteryNotLow())
    }
}
