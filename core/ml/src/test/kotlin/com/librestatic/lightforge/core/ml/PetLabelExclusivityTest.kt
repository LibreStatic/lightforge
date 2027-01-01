package com.librestatic.lightforge.core.ml

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scores are real ones, measured on photos of cats, corgis and other dogs. */
class PetLabelExclusivityTest {
    @Test
    fun `every animal found in the photo is stored`() {
        assertEquals(setOf("dog", "cat"), stored(label("cat", .98f), label("dog", .87f), found = listOf("cat", "dog")))
        assertEquals(setOf("dog", "cat"), stored(label("dog", .95f), found = listOf("dog", "cat", "dog", "cat")))
    }

    @Test
    fun `one animal stays one although the whole photo scores high for both`() {
        assertEquals(setOf("cat"), stored(label("dog", .92f), label("cat", .91f), found = listOf("cat")))
    }

    @Test
    fun `the animal found wins over the surer guess for the whole photo`() {
        // A corgi that the whole-photo recogniser takes for a cat.
        assertEquals(setOf("dog"), stored(label("cat", .93f), label("dog", .89f), found = listOf("dog")))
    }

    @Test
    fun `the surer species stays alone when no animal is found`() {
        assertEquals(setOf("dog"), stored(label("dog", .95f), label("cat", .89f)))
        assertEquals(setOf("dog"), stored(label("dog", .80f), label("cat", .80f)))
    }

    @Test
    fun `other animals never compete with dogs and cats or each other`() {
        assertEquals(
            setOf("bird", "horse", "grass", "cat"),
            stored(label("bird", .7f), label("horse", .7f), label("grass", .6f), label("cat", .9f), label("dog", .8f)),
        )
    }

    @Test
    fun `faint guesses alone store no pet and never run the detector`() {
        assertEquals(setOf("grass"), names(resolve(listOf(label("grass", .8f), label("dog", .5f))) { error("No pet here") }))
        assertEquals(setOf("grass"), names(resolve(listOf(label("grass", .8f))) { error("No pet here") }))
    }

    @Test
    fun `the animal seen alone names the box`() {
        // The detector takes this tabby for a dog; shown alone, the recogniser does not.
        assertEquals("cat", animal(AnimalBox(Anywhere, .19f, .67f), cat = .99f, dog = .79f))
        assertEquals("dog", animal(AnimalBox(Anywhere, .21f, .66f), cat = .82f, dog = .95f))
    }

    @Test
    fun `the detector decides when the animal seen alone looks like both`() {
        assertEquals("dog", animal(AnimalBox(Anywhere, .10f, .71f), cat = .92f, dog = .93f))
        assertEquals("cat", animal(AnimalBox(Anywhere, .70f, .10f), cat = 0f, dog = 0f))
        assertNull(animal(AnimalBox(Anywhere, .50f, .45f), cat = .90f, dog = .92f))
    }

    @Test
    fun `a weak box is not another animal`() {
        assertNull(animal(AnimalBox(Anywhere, .11f, .36f), cat = .74f, dog = .94f))
    }

    @Test
    fun `a stored animal is always sure enough for the albums`() {
        val kept = PetLabels.animal(AnimalBox(Anywhere, .10f, .45f), emptyList())
        assertTrue(kept!!.confidence >= ImageLabelMlEngine.MinConfidence)
    }

    @Test
    fun `a part too small for the recogniser is not shown to it`() {
        assertEquals(listOf(0, 0, 50, 100), PetLabels.pixels(PetRegion(0f, 0f, .5f, 1f), 100, 100, 32))
        assertNull(PetLabels.pixels(PetRegion(0f, 0f, .2f, 1f), 100, 100, 32))
    }

    private val Anywhere = PetRegion(0f, 0f, 1f, 1f)

    private fun stored(vararg labels: DetectedLabel, found: List<String> = emptyList()) =
        names(resolve(labels.toList()) { found.map { label(it, .8f) } })

    private fun resolve(labels: List<DetectedLabel>, animals: () -> List<DetectedLabel>) =
        runBlocking { PetLabels.resolve(labels) { animals() } }

    private fun animal(box: AnimalBox, cat: Float, dog: Float) =
        PetLabels.animal(box, listOf(label("cat", cat), label("dog", dog)))?.canonical

    private fun names(labels: List<DetectedLabel>) = labels.map { it.canonical }.toSet().also { assertEquals(it.size, labels.size) }

    private fun label(canonical: String, confidence: Float) = DetectedLabel(canonical, canonical, confidence)
}
