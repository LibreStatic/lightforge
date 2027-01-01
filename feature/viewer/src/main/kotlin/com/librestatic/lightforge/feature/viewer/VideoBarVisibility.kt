package com.librestatic.lightforge.feature.viewer

/**
 * Which parts of the bottom chrome a video shows. The thumbnail strip and the frame-saving
 * camera only make sense while the video is paused; picture-in-picture lives in the speed sheet.
 * When the strip is also how the person moves through the video (the frame strip setting), it stays
 * while playing: there is no seek bar then, so hiding it would leave no way to seek.
 */
internal data class VideoBarVisibility(
    val showFilmstrip: Boolean,
    val showSaveFrame: Boolean,
) {
    companion object {
        fun of(
            isVideo: Boolean,
            isPlaying: Boolean,
            hasSaveFrame: Boolean,
            videoReady: Boolean,
            stripSeeks: Boolean = false,
        ): VideoBarVisibility =
            VideoBarVisibility(
                showFilmstrip = !(isVideo && isPlaying) || stripSeeks,
                showSaveFrame = isVideo && hasSaveFrame && videoReady && !isPlaying,
            )
    }
}
