package com.librestatic.lightforge.core.designsystem

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * The picture of a tile that gets better while it is seen. The new one fades in at [alpha] over the one [behind],
 * which stays whole until the end, so there is no blink and nothing moves.
 */
@Stable
class SmoothPicture internal constructor(first: Bitmap?) {
    var picture by mutableStateOf(first)
        private set

    var behind by mutableStateOf<Bitmap?>(null)
        private set

    private val shown = Animatable(1f)
    val alpha: () -> Float = { shown.value }

    internal suspend fun show(next: Bitmap?, still: Boolean) {
        if (next !== picture) {
            val before = picture
            if (next != null && !still) {
                shown.snapTo(0f)
                behind = before
            }
            picture = next
        }
        // Also what a change halfway left unfinished.
        if (shown.value < 1f) if (still) shown.snapTo(1f) else shown.animateTo(1f, tween(if (behind == null) 120 else 250))
        behind = null
    }
}

/** [key] is the file: another one in the same place does not start with the picture of the one before. */
@Composable
fun rememberSmoothPicture(bitmap: Bitmap?, key: Any?): SmoothPicture {
    val still = rememberGalleryReducedMotion()
    val picture = remember(key) { SmoothPicture(bitmap) }
    LaunchedEffect(picture, bitmap, still) { picture.show(bitmap, still) }
    return picture
}
