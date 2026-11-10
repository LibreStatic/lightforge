package com.librestatic.lightforge.feature.videoeditor

import com.librestatic.lightforge.core.designsystem.MediaEditorArrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoEditorLayoutStoreTest {
    @Test
    fun mediaFractionsAreRememberedPerBucketAndArrangement() {
        val store = InMemoryVideoEditorLayoutStore()
        assertNull(store.mediaFraction("tall", MediaEditorArrangement.Stacked))
        store.saveMediaFraction("tall", MediaEditorArrangement.Stacked, 0.45f)
        store.saveMediaFraction("tall", MediaEditorArrangement.Beside, 0.3f)
        assertEquals(0.45f, store.mediaFraction("tall", MediaEditorArrangement.Stacked)!!, 0f)
        assertEquals(0.3f, store.mediaFraction("tall", MediaEditorArrangement.Beside)!!, 0f)
        assertNull(store.mediaFraction("wide", MediaEditorArrangement.Stacked))
        assertNull(store.mediaFraction("tall", MediaEditorArrangement.StackedTall))
    }
}
