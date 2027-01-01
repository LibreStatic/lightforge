package com.librestatic.lightforge.feature.petrecognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PetSelectionRulesTest {
    private fun card(id: Long, species: PetSpecies, free: Boolean = true, photo: Long = id) = PetPick(species, free, photo)

    private fun plan(vararg cards: PetPick) = petCreatePlan(cards.size, cards.toList())
    private fun suggest(vararg cards: PetPick) = petSuggestBlock(cards.size, cards.toList())

    @Test fun aKnownSpeciesNeedsNoQuestion() {
        assertEquals(PetCreatePlan.Ready(PetSpecies.Dog), plan(card(1, PetSpecies.Dog), card(2, PetSpecies.Dog)))
    }

    @Test fun uncertainAnimalsAskForTheSpecies() {
        assertEquals(PetCreatePlan.AskSpecies(null), plan(card(1, PetSpecies.Uncertain), card(2, PetSpecies.Uncertain)))
        assertEquals(PetCreatePlan.AskSpecies(PetSpecies.Cat), plan(card(1, PetSpecies.Uncertain), card(2, PetSpecies.Cat)))
    }

    @Test fun aSelectionThatCannotBeAGroupSaysWhy() {
        assertEquals(PetCreatePlan.Blocked(PetActionBlock.CatsAndDogs), plan(card(1, PetSpecies.Cat), card(2, PetSpecies.Dog), card(3, PetSpecies.Uncertain)))
        assertEquals(PetCreatePlan.Blocked(PetActionBlock.SamePhoto), plan(card(1, PetSpecies.Cat, photo = 7), card(2, PetSpecies.Cat, photo = 7)))
        assertEquals(PetCreatePlan.Blocked(PetActionBlock.NotFree), plan(card(1, PetSpecies.Cat, free = false)))
        assertEquals(PetCreatePlan.Blocked(PetActionBlock.NotFree), petCreatePlan(2, listOf(card(1, PetSpecies.Cat))))
    }

    @Test fun similarGroupsNeedOneAnimalOfAKnownSpecies() {
        assertNull(suggest(card(1, PetSpecies.Cat)))
        assertEquals(PetActionBlock.PickOne, suggest(card(1, PetSpecies.Cat), card(2, PetSpecies.Cat)))
        assertEquals(PetActionBlock.SpeciesUnknown, suggest(card(1, PetSpecies.Uncertain)))
        assertEquals(PetActionBlock.NotFree, suggest(card(1, PetSpecies.Cat, free = false)))
    }
}
