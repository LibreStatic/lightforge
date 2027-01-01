package com.librestatic.lightforge.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Media tiles that leave a grid (trash, restore, delete) fade out while the rest slide into the
 * gap, instead of vanishing. Tiles do not fade in, so paging in a new page or a placeholder turning
 * into its photo stays instant; reduced motion turns the animation off.
 *
 * [arriving] is for a grid that changes by itself while it is being looked at: what is new fades in
 * and the rest make room at one short, even pace, without overshooting.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LazyGridItemScope.galleryGridItemAnimation(arriving: Boolean = false): Modifier {
    if (rememberGalleryReducedMotion()) return Modifier
    if (arriving) return Modifier.animateItem(
        fadeInSpec = tween(ArrivalFadeMillis, delayMillis = ArrivalFadeDelayMillis),
        placementSpec = tween(ArrivalMoveMillis, easing = FastOutSlowInEasing),
        fadeOutSpec = tween(ArrivalFadeMillis),
    )
    val motion = MaterialTheme.motionScheme
    return Modifier.animateItem(
        fadeInSpec = null,
        placementSpec = motion.defaultSpatialSpec(),
        fadeOutSpec = motion.defaultEffectsSpec(),
    )
}

private const val ArrivalMoveMillis = 260
private const val ArrivalFadeMillis = 160
/** New tiles appear once the others have started to make room. */
private const val ArrivalFadeDelayMillis = 60
