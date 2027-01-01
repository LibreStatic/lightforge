package com.librestatic.lightforge.feature.viewer.sphere

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.opengl.GLSurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.librestatic.lightforge.feature.audioplayer.PlayingSound
import com.librestatic.lightforge.feature.viewer.OwnVideoDataSource
import com.librestatic.lightforge.core.mediastore.StereoLayout
import kotlinx.coroutines.delay
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Largest edge of the uploaded picture: the GL limit, but no more than this to bound memory (RGBA, ~75 MB). */
internal const val SphereMaxTextureEdge = 6144

private class GlSurface(val maxTextureSize: Int, val generation: Int)

/**
 * The stateful sphere viewer: owns the camera ([SphereView]), the GL surface, the drag / pinch gestures and
 * the optional rotation-vector sensor, and decodes the picture down to what the GPU can hold with
 * [NativeImageDecoder.screenPreview].
 */
@Composable
internal fun SphereViewerRoute(
    uri: Uri,
    target: SphereTarget,
    gyroEnabled: Boolean,
    onGyroChange: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val coverage = target.coverage
    val limits = remember(coverage) { SphereLimits.of(coverage) }
    var view by remember(limits) { mutableStateOf(SphereMath.initialView(limits)) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var load by remember(uri) { mutableStateOf(SphereLoad.Loading) }
    var glSurface by remember { mutableStateOf(GlSurface(0, 0)) }
    var glView by remember { mutableStateOf<GLSurfaceView?>(null) }
    val aspect = if (size.height > 0) size.width / size.height.toFloat() else 1f
    // A 360 video plays in its own player (the flat one is paused by the caller) into the renderer's surface.
    val player = remember(uri, target.video) {
        if (!target.video) null else ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OwnVideoDataSource.Factory(context)))
            .build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }
    val renderer = remember(player) {
        SphereRenderer(
            onMaxTextureSize = { max -> glSurface = GlSurface(max, glSurface.generation + 1) },
            video = player != null,
            onVideoSurface = { surface -> Handler(Looper.getMainLooper()).post { player?.setVideoSurface(surface) } },
            onFrameAvailable = {
                if (load == SphereLoad.Loading) load = SphereLoad.Ready
                glView?.requestRender()
            },
        ).also { it.eyeScale = target.stereo.eyeScale() }
    }
    var playing by remember(player) { mutableStateOf(true) }
    var positionMillis by remember(player) { mutableLongStateOf(0L) }
    var durationMillis by remember(player) { mutableLongStateOf(0L) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) PlayingSound.videoStarted(this) { player?.pause() } else PlayingSound.videoStopped(this)
            }
            override fun onPlayerError(error: PlaybackException) { load = SphereLoad.Failed }
        }
        player?.addListener(listener)
        onDispose {
            player?.removeListener(listener)
            PlayingSound.videoStopped(listener)
            // Detach the player from the surface and release it first; then drop the SurfaceTexture on the GL
            // thread, the only thread that touches it (onDrawFrame calls updateTexImage there).
            player?.clearVideoSurface()
            player?.release()
            val gl = glView
            if (gl != null) gl.queueEvent { renderer.release() } else renderer.release()
        }
    }
    LaunchedEffect(player) {
        while (player != null) {
            positionMillis = player.currentPosition.coerceAtLeast(0L)
            durationMillis = player.duration.coerceAtLeast(0L)
            delay(250)
        }
    }
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val rotationSensor = remember { sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    val alignment = remember { GyroAlignment() }
    var needsAlign by remember { mutableStateOf(true) }
    val latestView by rememberUpdatedState(view)
    val latestAspect by rememberUpdatedState(aspect)

    var resumed by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumed) { if (!resumed) player?.pause() }

    SideEffect {
        renderer.view = view
        renderer.coverage = coverage
        glView?.requestRender()
    }

    // The picture: decoded once the GL context says how large a texture may be, re-uploaded if the context was recreated.
    LaunchedEffect(uri, glSurface.generation, glView) {
        val gl = glView
        if (target.video || glSurface.maxTextureSize <= 0 || gl == null) return@LaunchedEffect
        val edge = minOf(glSurface.maxTextureSize, SphereMaxTextureEdge)
        try {
            val bitmap = withContext(Dispatchers.IO) { NativeImageDecoder(context.contentResolver).screenPreview(uri, edge, edge) }
            gl.queueEvent { renderer.setBitmap(bitmap) }
            gl.requestRender()
            load = SphereLoad.Ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            load = SphereLoad.Failed
        } catch (_: OutOfMemoryError) {
            load = SphereLoad.Failed
        }
    }

    // Motion control: the phone's attitude drives the view, paired with the current direction when it starts.
    val motionOn = gyroEnabled && rotationSensor != null && resumed
    DisposableEffect(motionOn) {
        if (!motionOn) return@DisposableEffect onDispose { }
        needsAlign = true
        val matrix = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val look = SphereGyro.deviceLook(matrix) ?: return
                if (needsAlign) {
                    alignment.align(latestView, look)
                    needsAlign = false
                } else {
                    view = SphereMath.clamp(alignment.map(look, latestView.fovDegrees), limits, latestAspect)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sensorManager.unregisterListener(listener) }
    }

    SphereViewerScreen(
        load = load,
        gyroAvailable = rotationSensor != null,
        gyroEnabled = gyroEnabled,
        onGyroChange = onGyroChange,
        onReset = {
            view = SphereMath.initialView(limits)
            needsAlign = true
        },
        onClose = onClose,
        playback = player?.let {
            SpherePlayback(
                isPlaying = playing,
                positionMillis = positionMillis,
                durationMillis = durationMillis,
                onPlayPause = { if (it.isPlaying) it.pause() else it.play() },
                onSeek = { target -> it.seekTo(target); positionMillis = target },
            )
        },
    ) {
        Box(
            Modifier.matchParentSize()
                .onSizeChanged { size = it }
                .pointerInput(limits) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val before = latestView
                        var next = SphereMath.drag(before, pan.x, pan.y, size.height.toFloat(), limits, latestAspect)
                        next = SphereMath.zoom(next, zoom, limits, latestAspect)
                        if (motionOn) {
                            alignment.nudge(
                                SphereMath.wrapDegrees(next.yawDegrees - before.yawDegrees),
                                next.pitchDegrees - before.pitchDegrees,
                            )
                        }
                        view = next
                    }
                },
        ) {
            AndroidView(
                factory = { ctx ->
                    GLSurfaceView(ctx).apply {
                        setEGLContextClientVersion(2)
                        preserveEGLContextOnPause = true
                        setRenderer(renderer)
                        renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    }
                },
                update = { gl ->
                    if (glView !== gl) glView = gl
                    if (resumed) gl.onResume() else gl.onPause()
                },
                onRelease = { glView = null },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun StereoLayout.eyeScale(): Pair<Float, Float> = when (this) {
    StereoLayout.Mono -> 1f to 1f
    StereoLayout.TopBottom -> 1f to 0.5f
    StereoLayout.LeftRight -> 0.5f to 1f
}
