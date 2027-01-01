package com.librestatic.lightforge.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaEditorLayoutChoicesTest {
    private val tall = 9f / 16f

    @Test
    fun usesThePreferredArrangementAndWritesNothingUntilChosen() {
        val store = InMemoryMediaEditorLayoutStore()
        val choices = MediaEditorLayoutChoices(store, mediaAspectBucket(tall), tall)
        assertEquals(preferredMediaEditorArrangement(tall), choices.arrangement)
        assertFalse(choices.fill)
        assertNull(choices.mediaFraction)
        assertNull(store.arrangement(mediaAspectBucket(tall)))
        assertNull(store.fill(mediaAspectBucket(tall)))
    }

    @Test
    fun choicesAreStoredPerBucketAndFractionPerArrangement() {
        val store = InMemoryMediaEditorLayoutStore()
        val bucket = mediaAspectBucket(tall)
        val choices = MediaEditorLayoutChoices(store, bucket, tall)
        choices.chooseArrangement(MediaEditorArrangement.Beside)
        choices.setFill(true)
        choices.setMediaFraction(0.4f)
        assertEquals(MediaEditorArrangement.Beside, store.arrangement(bucket))
        assertEquals(true, store.fill(bucket))
        assertEquals(0.4f, store.mediaFraction(bucket, MediaEditorArrangement.Beside)!!, 0f)

        choices.chooseArrangement(MediaEditorArrangement.Stacked)
        assertNull(choices.mediaFraction)
        choices.chooseArrangement(MediaEditorArrangement.Beside)
        assertEquals(0.4f, choices.mediaFraction!!, 0f)

        val reopened = MediaEditorLayoutChoices(store, bucket, tall)
        assertEquals(MediaEditorArrangement.Beside, reopened.arrangement)
        assertTrue(reopened.fill)
        assertEquals(0.4f, reopened.mediaFraction!!, 0f)
        assertNull(MediaEditorLayoutChoices(store, mediaAspectBucket(2f), 2f).mediaFraction)
    }

    @Test
    fun aForgottenFractionIsAutomaticAgainAlsoAfterReopening() {
        val store = InMemoryMediaEditorLayoutStore()
        val bucket = mediaAspectBucket(tall)
        val choices = MediaEditorLayoutChoices(store, bucket, tall)
        choices.setMediaFraction(0.3f)
        choices.setMediaFraction(Float.NaN)
        assertNull(choices.mediaFraction)
        assertNull(MediaEditorLayoutChoices(store, bucket, tall).mediaFraction)
    }
}
