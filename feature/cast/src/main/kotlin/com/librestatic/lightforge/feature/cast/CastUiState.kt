package com.librestatic.lightforge.feature.cast

/** What the Cast sheet and control bar show; one value for the whole feature. */
sealed interface CastUiState {
    /** Nothing is happening: the sheet is closed and no session runs. */
    data object Idle : CastUiState

    /** The sheet is open but the phone is not on Wi-Fi. */
    data object WifiOff : CastUiState

    /** The local-network permission was refused; discovery cannot run. */
    data object PermissionNeeded : CastUiState

    /** The sheet is open. [timedOut] turns into "no devices found" while nothing has answered. */
    data class Searching(val devices: List<RendererDevice> = emptyList(), val timedOut: Boolean = false) : CastUiState

    data class Casting(
        val deviceName: String,
        val title: String,
        val kind: CastKind,
        /** The item is being converted or handed to the renderer; no playback yet. */
        val preparing: Boolean,
        /** For photos in a slideshow this is whether the timer runs. */
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val volume: Int?,
        val index: Int,
        val count: Int,
        val slideshow: Boolean,
    ) : CastUiState {
        val hasPrevious: Boolean get() = index > 0
        val hasNext: Boolean get() = index + 1 < count
    }

    data class Error(val reason: CastErrorReason, val message: String, val deviceName: String?) : CastUiState
}

data class DiscoveryInputs(
    val searching: Boolean,
    val wifi: WifiState,
    val localNetworkGranted: Boolean,
    val devices: List<RendererDevice>,
    val timedOut: Boolean,
)

data class SessionInputs(
    val deviceName: String,
    val session: CastState,
    val queue: QueueState,
    val slideshowMode: Boolean,
    val slideshowRunning: Boolean,
)

/** Folds discovery and session state into one [CastUiState]; a live or failed session wins over discovery. */
object CastUiReducer {
    fun reduce(discovery: DiscoveryInputs, session: SessionInputs?): CastUiState {
        if (session != null) {
            val current = session.queue.current
            val count = session.queue.items.size
            when (val s = session.session) {
                is CastState.Connecting -> return Casting(session, current, count, preparing = true)
                is CastState.Casting -> return Casting(session, current, count, preparing = false, s)
                is CastState.Error -> return CastUiState.Error(s.reason, s.message, session.deviceName)
                CastState.Idle, CastState.Ended -> Unit
            }
        }
        if (!discovery.searching) return CastUiState.Idle
        if (discovery.wifi is WifiState.Off) return CastUiState.WifiOff
        if (!discovery.localNetworkGranted) return CastUiState.PermissionNeeded
        return CastUiState.Searching(discovery.devices, discovery.timedOut && discovery.devices.isEmpty())
    }

    private fun Casting(
        session: SessionInputs,
        current: CastItem?,
        count: Int,
        preparing: Boolean,
        playback: CastState.Casting? = null,
    ): CastUiState.Casting {
        val isPhoto = current?.kind == CastKind.Image
        return CastUiState.Casting(
            deviceName = session.deviceName,
            title = playback?.title ?: current?.title.orEmpty(),
            kind = current?.kind ?: CastKind.Video,
            preparing = preparing,
            playing = when {
                preparing -> false
                isPhoto -> !session.slideshowMode || session.slideshowRunning
                else -> playback?.playing ?: false
            },
            positionMs = playback?.positionMs ?: 0,
            durationMs = playback?.durationMs ?: current?.durationMs ?: 0,
            volume = playback?.volume,
            index = session.queue.index,
            count = count,
            slideshow = session.slideshowMode,
        )
    }
}
