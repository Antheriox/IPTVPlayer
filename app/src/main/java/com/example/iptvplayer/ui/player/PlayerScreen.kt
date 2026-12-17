package com.example.iptvplayer.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.cast.SessionAvailabilityListener
import com.example.iptvplayer.MainViewModel
import com.example.iptvplayer.cast.CastButton
import com.example.iptvplayer.cast.CastStreamProxy
import com.example.iptvplayer.cast.CastSupport
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.example.iptvplayer.data.PlayerSettingsStore
import com.example.iptvplayer.data.WatchProgressStore
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.compose.material.icons.filled.ZoomInMap
import androidx.compose.material.icons.filled.ZoomOutMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.media3.common.util.UnstableApi

/** Translucent black behind the status/navigation bars when they're shown over video. */
private const val SYSTEM_BAR_SCRIM = 0x66000000

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    viewModel: MainViewModel,
    streamUrl: String,
    title: String,
    seriesId: Int?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val progressStore = remember { WatchProgressStore(context) }
    val isInPip by viewModel.isInPipMode.collectAsState()

    var errorMessage by remember { mutableStateOf<String?>(null) }

    var controlsVisible by remember { mutableStateOf(false) }

    // Fit (whole picture, black bars) or fill (zoomed in, edges cropped).
    // Remembered between videos; pinch the video or use the button to switch.
    val settingsStore = remember { PlayerSettingsStore(context) }
    val zoomToFill by settingsStore.zoomToFill.collectAsState(initial = false)
    // Bumped on every switch, to briefly show which mode is now on.
    var zoomHintShownAt by remember { mutableStateOf(0L) }
    var zoomHintVisible by remember { mutableStateOf(false) }
    var zoomHintFill by remember { mutableStateOf(false) }
    val setZoomToFill: (Boolean) -> Unit = { fill ->
        scope.launch { settingsStore.setZoomToFill(fill) }
        zoomHintFill = fill
        zoomHintShownAt = System.nanoTime()
    }
    LaunchedEffect(zoomHintShownAt) {
        if (zoomHintShownAt == 0L) return@LaunchedEffect
        zoomHintVisible = true
        delay(1_200)
        zoomHintVisible = false
    }

    // Movies/series episodes get resume + progress tracking; live streams don't
    // have a meaningful "resume point" so they're left alone.
    val isVod = remember(streamUrl) {
        streamUrl.contains("/movie/") || streamUrl.contains("/series/")
    }

    // Shared, app-wide CastPlayer (null when the device has no Cast support).
    val castPlayer = remember { CastSupport.castPlayer(context) }
    var castDeviceName by remember { mutableStateOf<String?>(null) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(streamUrl))
            prepare()
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    errorMessage = "Couldn't play this stream (${error.errorCodeName}). " +
                        "The server may not support this format, or the link may be invalid."
                }
            })
        }
    }

    // Whichever player is currently in charge: the local ExoPlayer, or the
    // CastPlayer while a Chromecast session is active.
    var currentPlayer by remember { mutableStateOf<Player>(exoPlayer) }

    // CastPlayer doesn't report receiver-side load failures, so watch the
    // receiver's status directly: otherwise a stream the TV can't play just
    // leaves the phone saying "Casting" over a grey TV screen.
    val receiverWatcher = remember {
        object : RemoteMediaClient.Callback() {
            var client: RemoteMediaClient? = null

            override fun onStatusUpdated() {
                val status = client?.mediaStatus ?: return
                if (status.playerState == MediaStatus.PLAYER_STATE_IDLE &&
                    status.idleReason == MediaStatus.IDLE_REASON_ERROR
                ) {
                    errorMessage = "The Chromecast couldn't play this stream. The IPTV server " +
                        "may block casting, or the video/audio format isn't supported by Chromecast."
                }
            }

            fun attach(newClient: RemoteMediaClient?) {
                detach()
                client = newClient
                newClient?.registerCallback(this)
            }

            fun detach() {
                client?.unregisterCallback(this)
                client = null
            }
        }
    }

    // Hand playback over to the Chromecast, continuing where the phone was.
    fun playOnCast() {
        val cast = castPlayer ?: return
        if (currentPlayer === cast) return
        val position = exoPlayer.currentPosition
        exoPlayer.stop()
        val castMediaItem = CastSupport.buildCastMediaItem(context, streamUrl, title, isLive = !isVod)
        if (isVod) cast.setMediaItem(castMediaItem, position)
        else cast.setMediaItem(castMediaItem)
        cast.playWhenReady = true
        cast.prepare()
        currentPlayer = cast
        errorMessage = null
        receiverWatcher.attach(CastSupport.remoteMediaClient(context))
        castDeviceName = CastSupport.connectedDeviceName(context)
        viewModel.setCasting(true)
    }

    // Cast session ended (user tapped "stop casting", or the TV went away):
    // pick up again on the phone at the position the TV had reached.
    fun playOnPhone() {
        val cast = castPlayer
        if (cast == null || currentPlayer !== cast) return
        val position = if (isVod) cast.currentPosition else C.TIME_UNSET
        currentPlayer = exoPlayer
        castDeviceName = null
        errorMessage = null
        receiverWatcher.detach()
        CastStreamProxy.stop()
        viewModel.setCasting(false)
        if (position != C.TIME_UNSET && position > 0) exoPlayer.seekTo(position)
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
    }

    val castErrorListener = remember {
        object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = "The Chromecast couldn't play this stream (${error.errorCodeName}). " +
                    "Some IPTV servers or formats (e.g. MKV, raw .ts) aren't supported by Chromecast."
            }
        }
    }

    // Tells MainActivity a video is on screen, so it knows to enter
    // Picture-in-Picture if the user leaves the app (Home/Recents/app switch).
    DisposableEffect(Unit) {
        viewModel.setPlayerActive(true)
        onDispose { viewModel.setPlayerActive(false) }
    }

    // Force landscape for the duration of playback, restoring normal rotation
    // behavior on the way out. Safe against Activity recreation because the
    // manifest already declares orientation in configChanges (for PiP).
    DisposableEffect(Unit) {
        val previousOrientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            activity?.requestedOrientation =
                previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(streamUrl) {
        if (isVod) {
            val saved = progressStore.getProgress(streamUrl)
            if (saved != null && saved.durationMs > 0 &&
                saved.positionMs > 5_000 && saved.positionMs < saved.durationMs - 5_000
            ) {
                exoPlayer.seekTo(saved.positionMs)
            }
        }
        // Already connected to a Chromecast (e.g. via the Cast button on the
        // home screen)? Then send this channel/movie straight to the TV. Done
        // after the resume seek so the TV starts at the saved position too.
        if (castPlayer?.isCastSessionAvailable == true) playOnCast()
    }

    DisposableEffect(castPlayer) {
        val cast = castPlayer
        cast?.addListener(castErrorListener)
        cast?.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() = playOnCast()
            override fun onCastSessionUnavailable() = playOnPhone()
        })
        onDispose {
            if (cast != null) {
                cast.setSessionAvailabilityListener(null)
                cast.removeListener(castErrorListener)
                // Leaving the player = stop watching, on the TV too. The Cast
                // connection itself stays up, so the next channel casts directly.
                if (currentPlayer === cast) {
                    cast.stop()
                    cast.clearMediaItems()
                }
            }
            receiverWatcher.detach()
            CastStreamProxy.stop()
            viewModel.setCasting(false)
        }
    }

    LaunchedEffect(streamUrl) {
        if (isVod) {
            while (true) {
                delay(5_000)
                val duration = currentPlayer.duration
                val position = currentPlayer.currentPosition
                if (duration > 0) {
                    progressStore.saveProgress(
                        streamUrl = streamUrl,
                        positionMs = position,
                        durationMs = duration,
                        seriesId = seriesId,
                        episodeTitle = title
                    )
                }
            }
        }
    }

    // Immersive full screen while watching: the status bar (clock, notifications)
    // and the navigation bar (back/home/recents) are hidden, and the video is
    // laid out under where they were — including the camera cutout area — so it
    // gets the whole screen. They come back together with the player controls
    // when the screen is tapped (see the effect below), or briefly on an edge swipe.
    val window = activity?.window
    val insetsController = remember(window) {
        window?.let { WindowCompat.getInsetsController(it, it.decorView) }
    }
    DisposableEffect(window) {
        if (window == null || insetsController == null) return@DisposableEffect onDispose { }
        val previousBehavior = insetsController.systemBarsBehavior
        @Suppress("DEPRECATION") val previousStatusBarColor = window.statusBarColor
        @Suppress("DEPRECATION") val previousNavigationBarColor = window.navigationBarColor
        val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode
        } else null

        WindowCompat.setDecorFitsSystemWindows(window, false)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // When the bars are shown over the video, keep them see-through.
        @Suppress("DEPRECATION")
        window.statusBarColor = SYSTEM_BAR_SCRIM
        @Suppress("DEPRECATION")
        window.navigationBarColor = SYSTEM_BAR_SCRIM
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        insetsController.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            insetsController.systemBarsBehavior = previousBehavior
            WindowCompat.setDecorFitsSystemWindows(window, true)
            @Suppress("DEPRECATION")
            window.statusBarColor = previousStatusBarColor
            @Suppress("DEPRECATION")
            window.navigationBarColor = previousNavigationBarColor
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && previousCutoutMode != null) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = previousCutoutMode
                }
            }
        }
    }

    // System bars follow the player controls, like YouTube/Twitch: tap the video
    // and both appear; when the controls time out, both disappear again.
    // Re-applied after leaving PiP too, which can bring the bars back.
    val showSystemBars = controlsVisible && !isInPip
    LaunchedEffect(insetsController, showSystemBars, isInPip) {
        val controller = insetsController ?: return@LaunchedEffect
        if (showSystemBars) controller.show(WindowInsetsCompat.Type.systemBars())
        else controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    // App sent to the background without a mini player (Recents, locking the
    // phone, PiP not available, or the PiP window closed with its X): pause, but
    // keep this channel/movie open so it carries on when the user comes back.
    // (In PiP the app is only paused, not stopped, so the mini player keeps going.)
    // While casting the TV keeps playing, so nothing changes then.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var resumeOnReturn = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (currentPlayer === exoPlayer) {
                    resumeOnReturn = exoPlayer.playWhenReady
                    if (isVod) {
                        val duration = exoPlayer.duration
                        val position = exoPlayer.currentPosition
                        if (duration > 0) scope.launch {
                            progressStore.saveProgress(
                                streamUrl = streamUrl,
                                positionMs = position,
                                durationMs = duration,
                                seriesId = seriesId,
                                episodeTitle = title
                            )
                        }
                        exoPlayer.pause()
                    } else {
                        // Live: drop the connection instead of buffering in the
                        // background; we jump back to "live" on return.
                        exoPlayer.stop()
                    }
                }

                Lifecycle.Event.ON_START -> {
                    if (resumeOnReturn && currentPlayer === exoPlayer) {
                        if (!isVod) {
                            errorMessage = null
                            exoPlayer.seekToDefaultPosition()
                            exoPlayer.prepare()
                        }
                        exoPlayer.play()
                    }
                    resumeOnReturn = false
                }

                // Coming back to the app can bring the system bars back.
                Lifecycle.Event.ON_RESUME -> if (!controlsVisible) {
                    insetsController?.hide(WindowInsetsCompat.Type.systemBars())
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (isVod) {
                val duration = currentPlayer.duration
                val position = currentPlayer.currentPosition
                if (duration > 0) {
                    scope.launch {
                        progressStore.saveProgress(
                            streamUrl = streamUrl,
                            positionMs = position,
                            durationMs = duration,
                            seriesId = seriesId,
                            episodeTitle = title
                        )
                    }
                }
            }
            exoPlayer.release()
        }
    }

    // True black behind the video: the bars around a picture that doesn't match
    // the screen's shape stay dark (and on OLED screens those pixels are off).
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = {
                val playerView = PlayerView(context).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = exoPlayer
                    useController = true
                    setShowSubtitleButton(true)
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controlsVisible = visibility == View.VISIBLE
                        }
                    )
                    // The video fills the whole screen, but the controls (seek bar,
                    // buttons) stay clear of the camera cutout and of where the
                    // status/navigation bars appear when the screen is tapped.
                    // "Ignoring visibility" keeps that space fixed, so the controls
                    // don't jump around as the bars slide in and out.
                    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                        val safe = insets.getInsetsIgnoringVisibility(
                            WindowInsetsCompat.Type.systemBars() or
                                WindowInsetsCompat.Type.displayCutout()
                        )
                        view.findViewById<View>(androidx.media3.ui.R.id.exo_controller)
                            ?.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                        insets
                    }
                }
                PinchToZoomLayout(context).apply { addView(playerView) }
            },
            update = { layout ->
                val playerView = layout.getChildAt(0) as PlayerView
                val casting = currentPlayer !== exoPlayer
                // Zooming means nothing in the PiP window or while the video is on the TV.
                layout.onPinch = { zoomIn ->
                    if (!isInPip && !casting && zoomIn != zoomToFill) setZoomToFill(zoomIn)
                }
                playerView.resizeMode =
                    if (zoomToFill && !isInPip) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
                if (playerView.player !== currentPlayer) playerView.player = currentPlayer
                // No room (or need) for scrubbing controls in the tiny PiP window.
                playerView.useController = !isInPip
                // While casting the phone is just a remote: keep the controls up.
                playerView.controllerShowTimeoutMs = if (casting) 0 else 5_000
                playerView.controllerHideOnTouch = !casting
                if (casting) playerView.showController()
            },
            modifier = Modifier.fillMaxSize()
        )

        if (currentPlayer !== exoPlayer && errorMessage == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                    .padding(20.dp)
            ) {
                Icon(
                    Icons.Filled.Cast,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    castDeviceName?.let { "Casting to $it" } ?: "Casting to Chromecast",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        // Above the play/pause button, and a plain Text (not a Surface) so it
        // doesn't swallow taps meant for the controls underneath.
        if (zoomHintVisible && !isInPip) {
            Text(
                if (zoomHintFill) "Zoomed to fill" else "Original size",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(BiasAlignment(0f, -0.4f))
                    .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }

        if (errorMessage != null && !isInPip && (controlsVisible || currentPlayer !== exoPlayer)) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Text(
                    errorMessage!!,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }

        if (!isInPip && controlsVisible) Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
                )
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            ) {
                Surface(color = Color.Black.copy(alpha = 0.5f), shape = CircleShape) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                Surface(color = Color.Black.copy(alpha = 0.5f)) {
                    Text(title, color = Color.White, modifier = Modifier.padding(8.dp))
                }
                if (currentPlayer === exoPlayer) {
                    IconButton(onClick = { setZoomToFill(!zoomToFill) }) {
                        Surface(color = Color.Black.copy(alpha = 0.5f), shape = CircleShape) {
                            Icon(
                                if (zoomToFill) Icons.Filled.ZoomInMap else Icons.Filled.ZoomOutMap,
                                contentDescription =
                                    if (zoomToFill) "Show original size" else "Zoom to fill screen",
                                tint = Color.White,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                }
                // Hides itself when no Chromecast is on the network.
                CastButton()
            }
        }
    }
}
