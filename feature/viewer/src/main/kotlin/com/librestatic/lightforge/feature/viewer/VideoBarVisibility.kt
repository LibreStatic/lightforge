package com.librestatic.lightforge.feature.viewer

/**
 * Which parts of the bottom chrome a video shows. The thumbnail strip and the frame-saving
 * camera only make sense while the video is paused; picture-in-picture lives in the speed sheet.
 */
internal data class VideoBarVisibility(
    val showFilmstrip: Boolean,
    val showSaveFrame: Boolean,
) {
    companion object {
        fun of(isVideo: Boolean, isPlaying: Boolean, hasSaveFrame: Boolean, videoReady: Boolean): VideoBarVisibility =
            VideoBarVisibility(
                showFilmstrip = !(isVideo && isPlaying),
                showSaveFrame = isVideo && hasSaveFrame && videoReady && !isPlaying,
            )
    }
}
