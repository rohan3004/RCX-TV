package com.rcx.tv.ui.player

import android.view.Gravity
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.rcx.tv.data.Channel

/** The video. Its own composable so overlay changes never recompose (or re-layout) the PlayerView. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(player: ExoPlayer, resizeMode: Int, modifier: Modifier, channel: Channel? = null, keepScreenOn: Boolean = true,
                        onVideoSurface: ((android.view.Surface?) -> Unit)? = null) {
    // Debuggable builds only: a "novideo" file in the app's external files dir replaces the picture with
    // a neutral placeholder, so UI screenshots for the README never contain channel video.
    val ctx0 = LocalContext.current
    val noVideo = remember {
        (ctx0.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
            java.io.File(ctx0.getExternalFilesDir(null), "novideo").exists()
    }

    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    DisposableEffect(player, resizeMode, channel) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                playerViewRef?.let { view ->
                    view.post { applyAspectRatio(view, player, resizeMode, channel) }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }

    androidx.compose.foundation.layout.Box(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = if (noVideo) null else player
                    useController = false
                    clipChildren = false
                    clipToPadding = false
                    setBackgroundColor(android.graphics.Color.BLACK)
                    playerViewRef = this
                    // Surface.setFrameRate hook for the FrameRateMatcher (API 30+, no-op elsewhere).
                    if (onVideoSurface != null) {
                        (videoSurfaceView as? android.view.SurfaceView)?.holder?.addCallback(object : android.view.SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: android.view.SurfaceHolder) { onVideoSurface(holder.surface) }
                            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {}
                            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) { onVideoSurface(null) }
                        })
                    }
                    post { applyAspectRatio(this, player, resizeMode, channel) }
                }
            },
            update = { view ->
                playerViewRef = view
                // Let the TV sleep / screensaver run on a user pause, an error or the replay-ended prompt.
                view.keepScreenOn = keepScreenOn
                if (!noVideo && view.player !== player) {
                    view.player = player
                }
                applyAspectRatio(view, player, resizeMode, channel)
            },
            onRelease = { view ->
                if (playerViewRef === view) playerViewRef = null
                view.player = null
            },
            modifier = Modifier.fillMaxSize()
        )
        if (noVideo) {
            // Screenshot stand-in for channel video: a frame from "Big Buck Bunny" (CC BY 3.0, Blender
            // Foundation) placed in the app's files dir as novideo.jpg; plain dark if it's missing.
            val frame: androidx.compose.ui.graphics.ImageBitmap? = remember {
                runCatching {
                    android.graphics.BitmapFactory.decodeFile(java.io.File(ctx0.getExternalFilesDir(null), "novideo.jpg").path)
                        ?.asImageBitmap()
                }.getOrNull()
            }
            if (frame != null) androidx.compose.foundation.Image(
                frame, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clipToBounds(),
            ) else androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().drawBehind { drawRect(com.rcx.tv.theme.RcxDark.s1) })
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun applyAspectRatio(view: PlayerView, player: ExoPlayer, resizeMode: Int, channel: Channel? = null) {
    val contentFrame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame) ?: return
    val parentWidth = view.width.takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels
    val parentHeight = view.height.takeIf { it > 0 } ?: view.resources.displayMetrics.heightPixels

    val videoSize = player.videoSize
    val rawW = videoSize.width
    val rawH = videoSize.height
    val streamAspect = correctedStreamAspect(rawW, rawH, videoSize.pixelWidthHeightRatio, channel?.aspectRatio)

    val is43Stream = streamAspect < 1.5f
    val isSdStream = (rawH in 1..576) || (rawW in 1..1024 && rawH in 1..600)
    // FILL already stretches the decoded frame to the view. The extra 4:3 -> 16:9 widening is only for a
    // wide frame carrying 4:3 picture with burned-in side bars (e.g. Zee Talkies 1024x576); on a frame
    // that is itself 4:3 it pushed ~12.5% of the picture off each side.
    val wideFrame = isWideFrame(rawW, rawH, videoSize.pixelWidthHeightRatio)
    val fillWiden = (16.0f / 9.0f) / (4.0f / 3.0f) // ~1.3333334f

    val pX = if (contentFrame.width > 0) contentFrame.width / 2f else parentWidth / 2f
    val pY = if (contentFrame.height > 0) contentFrame.height / 2f else parentHeight / 2f
    contentFrame.pivotX = pX
    contentFrame.pivotY = pY
    contentFrame.translationX = 0f
    contentFrame.translationY = 0f

    contentFrame.layoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT,
        Gravity.CENTER
    )

    when (resizeMode) {
        0 -> { // Fit (Original view / Natural presentation)
            contentFrame.setAspectRatio(streamAspect)
            contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            contentFrame.scaleX = 1.0f
            contentFrame.scaleY = 1.0f
        }
        1, 3 -> { // Stretch / Fill (Full screen)
            contentFrame.setAspectRatio(streamAspect)
            contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL)
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            if ((is43Stream || isSdStream) && wideFrame) {
                // Stretch 4:3 broadcast content (pillarboxed in a 16:9 frame) horizontally to fill the screen
                contentFrame.scaleX = fillWiden
                contentFrame.scaleY = 1.0f
            } else {
                contentFrame.scaleX = 1.0f
                contentFrame.scaleY = 1.0f
            }
        }
        2, 4 -> { // Zoom (Crop black bars)
            contentFrame.setAspectRatio(streamAspect)
            contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            if (is43Stream || isSdStream) {
                // SD channels broadcasting in 16:9 windowbox/letterbox (like Zee Talkies 1024x576)
                // Scaling both X and Y by 1.34x crops both pillarbox and letterbox black bars,
                // displaying the widescreen movie full-screen with 100% natural proportions.
                val zoomFactor = 1.34f
                contentFrame.scaleX = zoomFactor
                contentFrame.scaleY = zoomFactor
            } else {
                // HD stream zoom to crop cinema letterboxes (2.35:1)
                contentFrame.scaleX = 1.15f
                contentFrame.scaleY = 1.15f
            }
        }
        5 -> { // 4:3 Forced (Classic television box format)
            contentFrame.setAspectRatio(4.0f / 3.0f)
            contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            if (is43Stream) {
                contentFrame.scaleX = 1.0f
                contentFrame.scaleY = 1.0f
            } else {
                // Squeeze 16:9 wide frame to 4:3 (75% width centered)
                contentFrame.scaleX = (4.0f / 3.0f) / (16.0f / 9.0f) // 0.75f
                contentFrame.scaleY = 1.0f
            }
        }
        6 -> { // 16:9 Forced (Widescreen format)
            contentFrame.setAspectRatio(16.0f / 9.0f)
            contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL)
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            if (is43Stream && wideFrame) {
                contentFrame.scaleX = fillWiden
                contentFrame.scaleY = 1.0f
            } else {
                contentFrame.scaleX = 1.0f
                contentFrame.scaleY = 1.0f
            }
        }
        else -> {
            contentFrame.setAspectRatio(streamAspect)
            contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            contentFrame.scaleX = 1.0f
            contentFrame.scaleY = 1.0f
        }
    }

    contentFrame.requestLayout()
}

/** The decoded frame is 16:9-shaped (unknown size counts as wide). Decides the FILL modes' 4:3 widening. */
internal fun isWideFrame(rawW: Int, rawH: Int, pixelAspect: Float): Boolean {
    if (rawW <= 0 || rawH <= 0) return true
    val par = if (pixelAspect > 0f) pixelAspect else 1f
    return rawW * par / rawH >= 1.5f
}
