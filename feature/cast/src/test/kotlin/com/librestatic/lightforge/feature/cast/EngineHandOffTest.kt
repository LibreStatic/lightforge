package com.librestatic.lightforge.feature.cast

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class EngineHandOffTest {
    @Test fun aQuickSecondTapDoesNotCloseTheEngineJustHandedOver() {
        val engine = Any()
        assertNull(staleEngine(engine, engine))
        assertNull(staleEngine(null, engine))
        val older = Any()
        assertSame(older, staleEngine(older, engine))
    }
}

