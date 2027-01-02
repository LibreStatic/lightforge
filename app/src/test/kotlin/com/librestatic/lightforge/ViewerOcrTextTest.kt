package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.MediaOcrEntity
import com.librestatic.lightforge.core.ml.OcrMlEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerOcrTextTest {
    private fun row(generation: Long, model: String = OcrMlEngine.ModelVersion) =
        MediaOcrEntity("external", 1L, generation, model, "Receipt", "receipt", "[]", 0L)

    @Test
    fun storedTextIsUsedOnlyForTheSameGenerationAndModel() {
        assertEquals("Receipt", currentOcrText(row(7L), 7L))
        assertNull(currentOcrText(row(7L), 8L))
        assertNull(currentOcrText(row(7L, "older-model"), 7L))
        assertNull(currentOcrText(null, 7L))
    }
}
