package com.librestatic.lightforge.feature.remotealbums

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class RemotePaceTest {
    @Test
    fun aHotPhoneOrOneThatSavesBatteryDoesTwoAtOnce() {
        val pace = RemotePace(12)
        assertEquals(12, pace.workers.value)
        pace.heat(PowerManager.THERMAL_STATUS_LIGHT)
        assertEquals("only warm", 12, pace.workers.value)
        pace.heat(PowerManager.THERMAL_STATUS_MODERATE)
        assertEquals(2, pace.workers.value)
        pace.heat(PowerManager.THERMAL_STATUS_SEVERE)
        assertEquals(2, pace.workers.value)
        pace.saving(true)
        pace.heat(PowerManager.THERMAL_STATUS_NONE)
        assertEquals("cool, but still saving battery", 2, pace.workers.value)
        pace.saving(false)
        assertEquals(12, pace.workers.value)
    }

    @Test
    fun eachReasonCountsOnlyWhileThePersonLetsIt() {
        for (whenHot in listOf(true, false)) for (whenSaving in listOf(true, false)) {
            for (hot in listOf(true, false)) for (saving in listOf(true, false)) {
                val pace = RemotePace(12)
                pace.choose(whenHot, whenSaving)
                pace.heat(if (hot) PowerManager.THERMAL_STATUS_SEVERE else PowerManager.THERMAL_STATUS_NONE)
                pace.saving(saving)
                val slowed = when {
                    hot && whenHot -> RemoteSlowed.Hot
                    saving && whenSaving -> RemoteSlowed.SavingBattery
                    else -> null
                }
                val case = "hot=$hot/$whenHot saving=$saving/$whenSaving"
                assertEquals(case, slowed, pace.slowed)
                assertEquals(case, if (slowed == null) 12 else 2, pace.workers.value)
            }
        }
    }

    @Test
    fun aChoiceAppliesWhileItIsSlowed() {
        val pace = RemotePace(12)
        pace.saving(true)
        pace.choose(whenHot = true, whenSaving = false)
        assertEquals(12, pace.workers.value)
        pace.choose(whenHot = true, whenSaving = true)
        assertEquals(2, pace.workers.value)
    }
}
