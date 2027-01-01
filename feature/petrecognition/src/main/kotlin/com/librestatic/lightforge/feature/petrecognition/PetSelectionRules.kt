package com.librestatic.lightforge.feature.petrecognition

/** Why a selection bar action cannot run on this selection; the screen says it in plain words. */
internal enum class PetActionBlock { NotFree, CatsAndDogs, SamePhoto, PickOne, SpeciesUnknown }

internal sealed interface PetCreatePlan {
    /** Every selected animal is already known to be [species]. */
    data class Ready(val species: PetSpecies) : PetCreatePlan
    /** The person has to say cat or dog first. [known] is the species some of the selection already has. */
    data class AskSpecies(val known: PetSpecies?) : PetCreatePlan
    data class Blocked(val reason: PetActionBlock) : PetCreatePlan
}

/** What the rules need from a selected card. [free]: neither in a group nor excluded. [photo]: its source photo. */
internal data class PetPick(val species: PetSpecies, val free: Boolean, val photo: Any)

internal fun PetObservationCard.pick() =
    PetPick(species, identityId == null && !excluded, source.key to source.generationAdded)

/** [selected] are the loaded cards; fewer than [selectedCount] means some cannot be checked. */
private fun allFree(selectedCount: Int, selected: List<PetPick>): Boolean =
    selected.size == selectedCount && selected.all { it.free }

/** What "Create group" does with this selection. Mirrors what [PetEdit.CreateIdentity] accepts. */
internal fun petCreatePlan(selectedCount: Int, selected: List<PetPick>): PetCreatePlan {
    if (selected.isEmpty() || !allFree(selectedCount, selected)) return PetCreatePlan.Blocked(PetActionBlock.NotFree)
    val known = selected.map { it.species }.filter { it != PetSpecies.Uncertain }.distinct()
    if (known.size > 1) return PetCreatePlan.Blocked(PetActionBlock.CatsAndDogs)
    if (selected.distinctBy { it.photo }.size != selected.size) {
        return PetCreatePlan.Blocked(PetActionBlock.SamePhoto)
    }
    return if (selected.any { it.species == PetSpecies.Uncertain }) PetCreatePlan.AskSpecies(known.singleOrNull())
    else PetCreatePlan.Ready(known.single())
}

/** Why "Find similar groups" cannot run, or null when it can: it compares exactly one animal of a known species. */
internal fun petSuggestBlock(selectedCount: Int, selected: List<PetPick>): PetActionBlock? = when {
    !allFree(selectedCount, selected) -> PetActionBlock.NotFree
    selectedCount != 1 -> PetActionBlock.PickOne
    selected.single().species == PetSpecies.Uncertain -> PetActionBlock.SpeciesUnknown
    else -> null
}
