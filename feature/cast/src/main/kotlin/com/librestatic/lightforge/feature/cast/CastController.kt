package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import androidx.core.content.ContextCompat
import com.librestatic.lightforge.feature.cast.jupnp.JupnpCastEngine
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the foreground service needs to start a session. */
internal class CastLaunch(
    val device: RendererDevice,
    val items: List<CastItem>,
    val startIndex: Int,
    val wifi: WifiState.Connected,
    val slideshowIntervalMs: Long?,
    /** The UPnP engine that found [device]; the service takes it over and closes it with the session. */
    val engine: JupnpCastEngine,
)

/** The engine of an earlier, never-started launch that [current] replaces; null when it is the same one. */
internal fun <T : Any> staleEngine(previous: T?, current: T): T? = previous?.takeIf { it !== current }

/** The running session as the controller sees it; created and closed by [CastForegroundService]. */
internal class CastRuntime(
    val device: RendererDevice,
    val session: CastSession,
    val slideshowIntervalMs: Long?,
    scope: CoroutineScope,
) {
    val queue: CastQueue get() = session.queue
    val slideshowMode: Boolean = slideshowIntervalMs != null
    val slideshowRunning = MutableStateFlow(false)

    init {
        // The timer stops by itself at the last photo; mirror that in the play/pause state.
        scope.launch {
            queue.state.collect { if (!it.hasNext && slideshowRunning.value) slideshowRunning.value = false }
        }
    }

    fun setSlideshowRunning(run: Boolean) {
        val interval = slideshowIntervalMs ?: return
        if (run) queue.startSlideshow(interval) else queue.stopSlideshow()
        slideshowRunning.value = run && queue.state.value.hasNext
    }

    fun next() {
        session.next()
        if (slideshowRunning.value) setSlideshowRunning(true)
    }

    fun previous() {
        session.previous()
        if (slideshowRunning.value) setSlideshowRunning(true)
    }
}

/**
 * Process-wide entry point of the Cast feature: the sheet drives discovery and starts sessions, the
 * foreground service owns them, and everything the UI shows comes from [state].
 */
@OptIn(ExperimentalCoroutinesApi::class)
object CastController {
    private const val SEARCH_TIMEOUT_MS = 12_000L
    private const val WIFI_CHECK_MS = 700L

    /** Discovery is UDP, and TVs that are waking up or on a weak signal miss the first question: ask again. */
    private val SEARCH_AGAIN_AFTER_MS = listOf(1_500L, 2_500L, 4_000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val searching = MutableStateFlow(false)
    private val wifi = MutableStateFlow<WifiState>(WifiState.Off)
    private val localNetworkGranted = MutableStateFlow(true)
    private val devices = MutableStateFlow<List<RendererDevice>>(emptyList())
    private val timedOut = MutableStateFlow(false)
    private val runtime = MutableStateFlow<CastRuntime?>(null)

    /** The system's view of the running cast; null while nothing is cast. */
    internal val mediaSession = MutableStateFlow<MediaSession.Token?>(null)

    private var discoveryJob: Job? = null
    private var launch: CastLaunch? = null

    @Volatile private var engine: JupnpCastEngine? = null
    @Volatile private var handedOff: JupnpCastEngine? = null

    private val discoveryInputs = combine(searching, wifi, localNetworkGranted, devices, timedOut) { s, w, g, d, t ->
        DiscoveryInputs(s, w, g, d, t)
    }

    private val sessionInputs = runtime.flatMapLatest { rt ->
        if (rt == null) {
            flowOf(null)
        } else {
            combine(rt.session.state, rt.queue.state, rt.slideshowRunning) { s, q, running ->
                SessionInputs(rt.device.friendlyName, s, q, rt.slideshowMode, running)
            }
        }
    }

    val state: StateFlow<CastUiState> =
        combine(discoveryInputs, sessionInputs) { d, s -> CastUiReducer.reduce(d, s) }
            .stateIn(scope, SharingStarted.Eagerly, CastUiState.Idle)

    // Discovery, owned by the sheet: runs only while it is open.

    fun startDiscovery(context: Context) {
        if (discoveryJob?.isActive == true) return
        wifi.value = WifiState.Checking
        val app = context.applicationContext
        devices.value = emptyList()
        timedOut.value = false
        localNetworkGranted.value = CastLocalNetwork.isGranted(app)
        searching.value = true
        discoveryJob = scope.launch {
            launch {
                wifiStates(app).collectLatest {
                    // "Off" is also what comes first, before the system reports the link: give it a moment.
                    if (it is WifiState.Off && wifi.value is WifiState.Checking) delay(WIFI_CHECK_MS)
                    wifi.value = it
                }
            }
            combine(wifi, localNetworkGranted) { w, g -> w to g }
                .distinctUntilChanged()
                .collectLatest { (w, granted) -> if (w is WifiState.Connected && granted) discover(app, w) }
        }
    }

    fun stopDiscovery() {
        searching.value = false
        discoveryJob?.cancel()
        discoveryJob = null
    }

    /** Searches again, e.g. after the local-network permission was granted or nothing was found. */
    fun retry(context: Context) {
        stopDiscovery()
        dismiss()
        startDiscovery(context)
    }

    private suspend fun discover(app: Context, w: WifiState.Connected) = coroutineScope {
        val found = JupnpCastEngine(w, multicastLock = MulticastLockHolder(app))
        val timeout = launch {
            delay(SEARCH_TIMEOUT_MS)
            timedOut.value = true
        }
        try {
            withContext(Dispatchers.IO) { found.start() }
            engine = found
            launch(Dispatchers.IO) {
                SEARCH_AGAIN_AFTER_MS.forEach { delay(it); found.searchAgain() }
            }
            found.devices.collect { devices.value = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            localNetworkGranted.value = false
        } catch (e: IOException) {
            // A blocked local network surfaces as a socket error before the permission is granted.
            if (!CastLocalNetwork.isGranted(app)) localNetworkGranted.value = false else timedOut.value = true
        } finally {
            timeout.cancel()
            // A cast in progress keeps the engine; otherwise it ends with the search.
            if (handedOff === found) handedOff = null else found.close()
            if (engine === found) engine = null
        }
    }

    // Sessions.

    /** Starts casting [items] to [device]; false when the phone is off Wi-Fi or there is nothing to cast. */
    fun cast(
        context: Context,
        device: RendererDevice,
        items: List<CastItem>,
        startIndex: Int,
        slideshowIntervalMs: Long? = null,
    ): Boolean {
        val w = wifi.value as? WifiState.Connected ?: return false
        val found = engine ?: return false
        if (items.isEmpty()) return false
        // A quick second tap reuses the engine the service has not taken yet: only a different, abandoned one is closed.
        staleEngine(launch?.engine, found)?.close()
        launch?.items?.let(::endPermits)
        launch = CastLaunch(device, items, startIndex, w, slideshowIntervalMs, found)
        handedOff = found
        found.stopSearching()
        stopDiscovery()
        val intent = Intent(context, CastForegroundService::class.java).setAction(CastForegroundService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
        return true
    }

    internal fun takeLaunch(): CastLaunch? = launch.also { launch = null }

    internal fun attach(newRuntime: CastRuntime) {
        runtime.value = newRuntime
    }

    /** A finished session disappears; a failed one stays until [dismiss] so the sheet can explain it. */
    internal fun detach(old: CastRuntime) {
        endPermits(old.queue.state.value.items)
        if (runtime.value === old && old.session.state.value !is CastState.Error) runtime.value = null
    }

    /** Clears a failed session. */
    fun dismiss() {
        val rt = runtime.value ?: return
        if (rt.session.state.value is CastState.Error) runtime.value = null
    }

    /** What a server lends for one cast is over with it. */
    private fun endPermits(items: List<CastItem>) = items.forEach { it.permit?.end() }

    fun togglePlayPause() {
        val rt = runtime.value ?: return
        val ui = state.value as? CastUiState.Casting ?: return
        when {
            ui.kind == CastKind.Image -> if (rt.slideshowMode) rt.setSlideshowRunning(!rt.slideshowRunning.value)
            ui.playing -> rt.session.pause()
            else -> rt.session.play()
        }
    }

    fun seekTo(positionMs: Long) { runtime.value?.session?.seekTo(positionMs) }
    fun setVolume(percent: Int) { runtime.value?.session?.setVolume(percent) }
    fun adjustVolume(deltaPercent: Int) { runtime.value?.session?.adjustVolume(deltaPercent) }
    fun next() { runtime.value?.next() }
    fun previous() { runtime.value?.previous() }

    /** Ends the session; the service stops once the renderer has been told. */
    fun stop(context: Context? = null) {
        val rt = runtime.value
        if (rt == null || rt.session.state.value is CastState.Error) {
            runtime.value = null
            context?.stopService(Intent(context, CastForegroundService::class.java))
            return
        }
        rt.session.end()
    }
}
