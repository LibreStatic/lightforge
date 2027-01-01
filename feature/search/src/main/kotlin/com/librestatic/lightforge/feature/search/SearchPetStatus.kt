package com.librestatic.lightforge.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons

enum class SearchedPet { Dog, Cat }

/** How far the app got looking for pets, for a pet search that found nothing. */
sealed interface PetCheck {
    /** Nothing looks for pets and no photo was ever checked. */
    data object Off : PetCheck

    /** [checked] of [total] photos were looked at. [wholeLibrary] is false when the rest is not being checked. */
    data class Partial(val checked: Long, val total: Long, val wholeLibrary: Boolean) : PetCheck

    /** Every photo was looked at. */
    data object Done : PetCheck
}

data class SearchPetStatus(val pet: SearchedPet, val check: PetCheck)

/** The state of a pet search from what the recogniser reports. */
fun petCheckOf(on: Boolean, wholeLibrary: Boolean, checked: Long, total: Long): PetCheck = when {
    !on && (checked <= 0 || total <= 0) -> PetCheck.Off
    total > 0 && checked >= total -> PetCheck.Done
    else -> PetCheck.Partial(checked.coerceIn(0, total.coerceAtLeast(0)), total.coerceAtLeast(0), on && wholeLibrary)
}

/** Says plainly that no dogs or cats were found, whether the photos were checked at all, and what to do about it. */
@Composable
internal fun SearchNoPets(status: SearchPetStatus, onCheckPhotos: (() -> Unit)?, modifier: Modifier = Modifier) {
    val dog = status.pet == SearchedPet.Dog
    val check = status.check
    val (title, body, action) = when (check) {
        PetCheck.Off -> Triple(
            stringResource(if (dog) R.string.search_no_dogs else R.string.search_no_cats),
            stringResource(R.string.search_pets_off_body),
            stringResource(R.string.search_pets_turn_on),
        )
        is PetCheck.Partial -> Triple(
            stringResource(if (dog) R.string.search_no_dogs_yet else R.string.search_no_cats_yet),
            when {
                check.total == 0L -> stringResource(R.string.search_pets_starting_body)
                check.wholeLibrary -> stringResource(R.string.search_pets_checking_body, check.checked, check.total)
                else -> stringResource(R.string.search_pets_partial_body, check.checked, check.total)
            },
            if (check.wholeLibrary) null else stringResource(R.string.search_pets_check_all),
        )
        PetCheck.Done -> Triple(
            stringResource(if (dog) R.string.search_no_dogs else R.string.search_no_cats),
            stringResource(R.string.search_pets_done_body),
            null,
        )
    }
    GalleryEmptyState(
        title = title,
        body = body,
        icon = GalleryIcons.Pet,
        hero = true,
        actionLabel = action.takeIf { onCheckPhotos != null },
        onAction = onCheckPhotos.takeIf { action != null },
        modifier = modifier,
    )
}
