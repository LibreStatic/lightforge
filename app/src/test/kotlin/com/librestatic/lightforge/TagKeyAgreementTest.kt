package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.normalizeMediaTag
import com.librestatic.lightforge.core.designsystem.tagKey
import org.junit.Assert.assertEquals
import org.junit.Test

/** The editor's suggestion key and the stored tag key are two copies of one rule; they must never drift. */
class TagKeyAgreementTest {
    @Test fun agreeOnDiacriticsCaseAndWhitespace() {
        listOf(
            "Café", "ÁRBOL  de   Navidad", "  Niño\t\nPequeño ", "Ångström", "ﬁancé", "naïve  CAFÉ", "", "   ", "München-2024", "İstanbul",
        ).forEach { assertEquals(it, tagKey(it), normalizeMediaTag(it)) }
    }
}
