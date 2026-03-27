package era.ui.call

import android.content.Context
import android.graphics.SurfaceTexture
import android.net.Uri
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import era.EraApp
import era.databinding.IncomingCallDialogBinding
import org.linphone.core.Call
import org.linphone.core.MediaDirection
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.interfaces.IVLCVout
import java.net.URLEncoder

/**
 * Encapsulates all video-related logic for the call dialog:
 * - Linphone remote/local video windows setup and teardown
 * - VLC RTSP preview for intercom ringing phase
 * - Aspect ratio calculations and device rotation
 * - Camera enable/disable and local preview rotation
 *
 * Owns the VLC player lifecycle. The dialog must call [release] in onDestroyView.
 */
class CallVideoHelper(
    private val app: EraApp,
    private val contextProvider: () -> Context,
    private val isSmartphone: () -> Boolean
) {

    companion object {
        private const val TAG = "CallVideoHelper"
        private const val LOCAL_PREVIEW_MAX_WIDTH_DP = 160f
        private const val LOCAL_PREVIEW_MAX_HEIGHT_DP = 120f
    }

    private var videoSurface: Surface? = null
    private var libVlc: LibVLC? = null
    private var vlcPlayer: VlcMediaPlayer? = null
    var isPreviewStreaming: Boolean = false
        private set

    val vlcVideoLayoutListener = IVLCVout.OnNewVideoLayoutListener {
            _, width, height, _, _, sarNum, sarDen ->
        val w = if (sarNum > 0 && sarDen > 0) width * sarNum / sarDen else width
        pendingVlcLayout?.invoke(w, height)
    }

    /** Set by the dialog so VLC layout events can update the correct view */
    var pendingVlcLayout: ((Int, Int) -> Unit)? = null

    // ── Linphone video windows ───────────────────────────────────────────

    /**
     * Configures the Linphone Core's video windows using TextureViews from the layout.
     * Only sets up if the call has video enabled.
     */
    fun setupVideoViews(binding: IncomingCallDialogBinding) {
        val call = app.core.currentCall ?: return
        val videoEnabled = call.currentParams?.isVideoEnabled == true ||
                call.remoteParams?.isVideoEnabled == true
        Log.d(TAG, "setupVideoViews: videoEnabled=$videoEnabled, state=${call.state}")

        if (videoEnabled) {
            binding.remoteVideoVlc.visibility = View.GONE
            binding.remoteVideoLinphone.visibility = View.VISIBLE

            if (binding.remoteVideoLinphone.isAvailable) {
                app.core.nativeVideoWindowId = binding.remoteVideoLinphone
                Log.d(TAG, "nativeVideoWindowId set immediately (surface available)")
            } else {
                binding.remoteVideoLinphone.surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            app.core.nativeVideoWindowId = binding.remoteVideoLinphone
                            Log.d(TAG, "nativeVideoWindowId set via listener (w=$w, h=$h)")
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                Log.d(TAG, "Waiting for remoteVideoLinphone surface")
            }

            updateLinphoneDeviceRotation()
            app.core.isVideoCaptureEnabled = true
            app.core.isVideoDisplayEnabled = true
            Log.d(TAG, "Video capture/display enabled. Device: ${app.core.videoDevice}")

            if (binding.videoContainer.visibility != View.VISIBLE) {
                setVideoContainerVisible(binding, true)
                adjustHeaderMarginsForVideo(binding, true)
                Log.d(TAG, "Video container made visible for early media/preview")
            }
        } else {
            app.core.isVideoCaptureEnabled = false
            app.core.isVideoDisplayEnabled = false
            Log.d(TAG, "Video disabled as not enabled in params")
        }
    }

    /**
     * Releases the video windows by setting them to null in the Linphone Core.
     */
    fun releaseVideoViews(binding: IncomingCallDialogBinding) {
        if (!app.isCoreStopped) {
            app.core.nativeVideoWindowId = null
            app.core.nativePreviewWindowId = null
        }
        binding.localPreview.visibility = View.GONE
    }

    /**
     * Enables the local camera, updates call params to SendRecv,
     * shows the local preview PiP.
     */
    fun enableCamera(call: Call, binding: IncomingCallDialogBinding) {
        updateLinphoneDeviceRotation()
        app.core.isVideoCaptureEnabled = true
        app.core.isVideoDisplayEnabled = true

        val params = app.core.createCallParams(call)
        params?.isVideoEnabled = true
        params?.videoDirection = MediaDirection.SendRecv
        call.update(params)

        binding.localPreview.visibility = View.VISIBLE
        app.core.nativePreviewWindowId = binding.localPreview
        applyLocalPreviewRotation(binding)

        Log.d(TAG, "Camera enabled for call")
    }

    /**
     * Handles a mid-call re-INVITE from the remote side (UpdatedByRemote).
     */
    fun handleUpdatedByRemote(
        binding: IncomingCallDialogBinding,
        isCameraEnabled: Boolean
    ) {
        val call = app.core.currentCall ?: return
        val remoteWantsVideo = call.remoteParams?.isVideoEnabled == true
        val remoteSending = isRemoteSendingVideo(call)

        Log.d(TAG, "UpdatedByRemote: remoteWantsVideo=$remoteWantsVideo, " +
                "remoteSending=$remoteSending, isCameraEnabled=$isCameraEnabled")

        if (remoteWantsVideo) {
            val params = app.core.createCallParams(call)
            params?.isVideoEnabled = true
            params?.videoDirection = if (isCameraEnabled) MediaDirection.SendRecv else MediaDirection.RecvOnly
            call.acceptUpdate(params)

            setVideoContainerVisible(binding, true)
            adjustHeaderMarginsForVideo(binding, true)
            app.core.isVideoDisplayEnabled = true
            app.core.isVideoCaptureEnabled = true

            if (remoteSending) {
                app.core.nativeVideoWindowId = binding.remoteVideoLinphone
                Log.d(TAG, "Accepted remote video — remote sending (dir=${params?.videoDirection})")
            } else {
                if (isCameraEnabled) {
                    binding.localPreview.visibility = View.VISIBLE
                    app.core.nativePreviewWindowId = binding.localPreview
                    applyLocalPreviewRotation(binding)
                }
                Log.d(TAG, "Accepted remote video-upgrade — remote RecvOnly (dir=${params?.videoDirection})")
            }
        } else {
            val params = app.core.createCallParams(call)
            params?.isVideoEnabled = isCameraEnabled
            if (isCameraEnabled) {
                params?.videoDirection = MediaDirection.SendOnly
            } else {
                params?.isVideoEnabled = false
            }
            call.acceptUpdate(params)

            app.core.nativeVideoWindowId = null
            clearRemoteVideoSurface(binding)

            if (!isCameraEnabled) {
                setVideoContainerVisible(binding, false)
                adjustHeaderMarginsForVideo(binding, false)
            }

            Log.d(TAG, "Accepted remote video-off (our camera=$isCameraEnabled)")
        }
    }

    fun isRemoteSendingVideo(call: Call): Boolean {
        val dir = call.remoteParams?.videoDirection
        return dir == MediaDirection.SendRecv || dir == MediaDirection.SendOnly
    }

    // ── Aspect ratio ─────────────────────────────────────────────────────

    fun updateVideoAspectRatio(
        targetView: View,
        binding: IncomingCallDialogBinding,
        videoWidth: Int,
        videoHeight: Int
    ) {
        if (videoWidth <= 0 || videoHeight <= 0) return

        val container = binding.videoContainer
        container.post {
            val availW = container.width
            val availH = container.height
            if (availW <= 0 || availH <= 0) return@post

            val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
            val containerRatio = availW.toFloat() / availH.toFloat()

            val finalWidth: Int
            val finalHeight: Int

            if (containerRatio > videoRatio) {
                finalHeight = availH
                finalWidth = (availH * videoRatio).toInt()
            } else {
                finalWidth = availW
                finalHeight = (availW / videoRatio).toInt()
            }

            val tvParams = targetView.layoutParams as FrameLayout.LayoutParams
            tvParams.width = finalWidth
            tvParams.height = finalHeight
            tvParams.gravity = android.view.Gravity.CENTER
            targetView.layoutParams = tvParams

            val containerParams = container.layoutParams as LinearLayout.LayoutParams
            if (isSmartphone()) {
                containerParams.width = LinearLayout.LayoutParams.MATCH_PARENT
                containerParams.height = 0
                containerParams.weight = 1f
            } else {
                containerParams.width = LinearLayout.LayoutParams.MATCH_PARENT
                containerParams.height = finalHeight
                containerParams.weight = 0f
            }
            container.layoutParams = containerParams
        }
    }

    fun resetVideoSize(targetView: View, binding: IncomingCallDialogBinding) {
        val tvParams = targetView.layoutParams as FrameLayout.LayoutParams
        tvParams.width = FrameLayout.LayoutParams.MATCH_PARENT
        tvParams.height = FrameLayout.LayoutParams.MATCH_PARENT
        tvParams.gravity = android.view.Gravity.CENTER
        targetView.layoutParams = tvParams

        val containerParams = binding.videoContainer.layoutParams as LinearLayout.LayoutParams
        containerParams.height = 0
        containerParams.weight = 1f
        binding.videoContainer.layoutParams = containerParams
    }

    fun updateLocalPreviewAspectRatio(binding: IncomingCallDialogBinding, camWidth: Int, camHeight: Int) {
        if (camWidth <= 0 || camHeight <= 0) return

        val density = binding.root.resources.displayMetrics.density
        val rotation = binding.localPreview.rotation
        val isRotated = (rotation == 90f || rotation == 270f)
        val visualWidth = if (isRotated) camHeight else camWidth
        val visualHeight = if (isRotated) camWidth else camHeight

        val maxW = (LOCAL_PREVIEW_MAX_WIDTH_DP * density).toInt()
        val maxH = (LOCAL_PREVIEW_MAX_HEIGHT_DP * density).toInt()
        val camRatio = visualWidth.toFloat() / visualHeight.toFloat()

        val finalW: Int
        val finalH: Int

        if (camRatio >= maxW.toFloat() / maxH.toFloat()) {
            finalW = maxW
            finalH = (maxW / camRatio).toInt()
        } else {
            finalH = maxH
            finalW = (maxH * camRatio).toInt()
        }

        val params = binding.localPreview.layoutParams as FrameLayout.LayoutParams
        params.width = finalW
        params.height = finalH
        binding.localPreview.layoutParams = params

        Log.d(TAG, "Local preview aspect: cam=${camWidth}x${camHeight}, rotated=$isRotated, " +
                "visual=${visualWidth}x${visualHeight}, pip=${finalW}x${finalH}")
    }

    // ── Device rotation ──────────────────────────────────────────────────

    fun updateLinphoneDeviceRotation() {
        try {
            val ctx = contextProvider()
            val display = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                ctx.display
            } else {
                @Suppress("DEPRECATION")
                (ctx as? android.app.Activity)?.windowManager?.defaultDisplay
            }
            val rotation = when (display?.rotation) {
                Surface.ROTATION_0 -> 0
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            app.core.deviceRotation = rotation
        } catch (e: Exception) {
            Log.e(TAG, "Error updating device rotation: ${e.message}")
        }
    }

    fun applyLocalPreviewRotation(binding: IncomingCallDialogBinding) {
        if (!isSmartphone()) {
            binding.localPreview.rotation = 0f
            return
        }

        try {
            val ctx = contextProvider()
            val cameraManager = ctx.getSystemService(Context.CAMERA_SERVICE)
                    as android.hardware.camera2.CameraManager

            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) ==
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT
            }

            if (cameraId == null) {
                Log.w(TAG, "Front camera not found, skipping rotation fix")
                binding.localPreview.rotation = 0f
                return
            }

            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val sensorOrientation = chars.get(
                android.hardware.camera2.CameraCharacteristics.SENSOR_ORIENTATION
            ) ?: 0

            val display = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                ctx.display
            } else {
                @Suppress("DEPRECATION")
                (ctx as? android.app.Activity)?.windowManager?.defaultDisplay
            }

            val displayDegrees = when (display?.rotation) {
                Surface.ROTATION_0   -> 0
                Surface.ROTATION_90  -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }

            val rotation = (sensorOrientation - displayDegrees + 90) % 360
            binding.localPreview.rotation = rotation.toFloat()

            Log.d(TAG, "Camera rotation: sensor=$sensorOrientation, display=$displayDegrees, applied=$rotation")

        } catch (e: Exception) {
            Log.e(TAG, "Error reading camera orientation: ${e.message}", e)
            binding.localPreview.rotation = 0f
        }
    }

    // ── Video container visibility ───────────────────────────────────────

    fun setVideoContainerVisible(binding: IncomingCallDialogBinding, visible: Boolean) {
        if (visible) {
            binding.videoContainer.visibility = View.VISIBLE
            binding.spacer.visibility = View.GONE
        } else {
            binding.videoContainer.visibility = View.GONE
            binding.spacer.visibility = View.VISIBLE
            val containerParams = binding.videoContainer.layoutParams as LinearLayout.LayoutParams
            containerParams.height = 0
            containerParams.weight = 1f
            binding.videoContainer.layoutParams = containerParams
        }
    }

    fun adjustHeaderMarginsForVideo(binding: IncomingCallDialogBinding, isVideoCall: Boolean) {
        val isPortrait = binding.root.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        if (isVideoCall && isSmartphone()) {
            if (isPortrait) {
                // In portrait, keep header visible but compact
                binding.headerContainer.visibility = View.VISIBLE
                binding.headerContainer.setPadding(
                    binding.headerContainer.paddingLeft,
                    dpToPx(binding.root, 8),
                    binding.headerContainer.paddingRight,
                    dpToPx(binding.root, 4)
                )
            } else {
                // In landscape on smartphone, hide header to maximize video space
                binding.headerContainer.visibility = View.GONE
            }
        } else {
            binding.headerContainer.visibility = View.VISIBLE
            binding.headerContainer.setPadding(
                binding.headerContainer.paddingLeft,
                dpToPx(binding.root, 20),
                binding.headerContainer.paddingRight,
                dpToPx(binding.root, 8)
            )
        }
    }

    private fun dpToPx(view: View, dp: Int): Int {
        return (dp * view.resources.displayMetrics.density).toInt()
    }

    fun clearRemoteVideoSurface(binding: IncomingCallDialogBinding) {
        try {
            val surfaceTexture = binding.remoteVideoLinphone.surfaceTexture ?: return
            val surface = Surface(surfaceTexture)
            val canvas = surface.lockCanvas(null)
            canvas.drawColor(android.graphics.Color.TRANSPARENT)
            surface.unlockCanvasAndPost(canvas)
            surface.release()
            Log.d(TAG, "Remote video surface cleared to transparent")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear remote video surface: ${e.message}", e)
        }
    }

    // ── VLC RTSP preview ─────────────────────────────────────────────────

    fun startRtspPreview(binding: IncomingCallDialogBinding, url: String) {
        stopVlcPlayer()

        binding.remoteVideoLinphone.visibility = View.INVISIBLE
        binding.remoteVideoVlc.visibility = View.VISIBLE

        setVideoContainerVisible(binding, true)
        adjustHeaderMarginsForVideo(binding, true)
        isPreviewStreaming = true
        Log.d(TAG, "Starting libVLC for URL: $url")

        var encodedUrl = url
        try {
            val uri = Uri.parse(url)
            val userInfo = uri.userInfo
            if (userInfo != null && userInfo.contains(":")) {
                val parts = userInfo.split(":", limit = 2)
                val username = parts[0]
                val password = parts.getOrNull(1) ?: ""
                val encodedUsername = URLEncoder.encode(username, "UTF-8")
                val encodedPassword = URLEncoder.encode(password, "UTF-8")
                encodedUrl = "${uri.scheme}://${encodedUsername}:${encodedPassword}@${uri.host}" +
                        "${if (uri.port != -1) ":${uri.port}" else ""}${uri.path ?: ""}" +
                        "${if (uri.query != null) "?${uri.query}" else ""}"
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error encoding RTSP URL: ${e.message}", e)
        }

        val options = ArrayList<String>().apply {
            add("--no-video-title-show")
            add("--no-audio")
            add("-vv")
        }
        libVlc = LibVLC(contextProvider(), options)

        // Wire VLC layout callback to update the VLC TextureView aspect ratio
        pendingVlcLayout = { w, h ->
            updateVideoAspectRatio(binding.remoteVideoVlc, binding, w, h)
        }

        try {
            val media = Media(libVlc, Uri.parse(encodedUrl))
            vlcPlayer = VlcMediaPlayer(libVlc)

            vlcPlayer?.vlcVout?.addCallback(object : IVLCVout.Callback {
                override fun onSurfacesCreated(vlcVout: IVLCVout?) {
                    Log.d(TAG, "VLC surfaces created")
                }
                override fun onSurfacesDestroyed(vlcVout: IVLCVout?) {
                    Log.d(TAG, "VLC surfaces destroyed")
                }
            })

            vlcPlayer?.media = media
            media.release()

            vlcPlayer?.setEventListener { event ->
                when (event.type) {
                    VlcMediaPlayer.Event.MediaChanged -> Log.d(TAG, "libVLC media changed")
                    VlcMediaPlayer.Event.Opening -> Log.d(TAG, "libVLC opening stream")
                    VlcMediaPlayer.Event.Buffering -> Log.d(TAG, "libVLC buffering: ${event.buffering}")
                    VlcMediaPlayer.Event.Playing -> Log.d(TAG, "libVLC started playing")
                    else -> {}
                }
            }

            binding.remoteVideoVlc.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                    videoSurface = Surface(surfaceTexture)
                    vlcPlayer?.vlcVout?.setVideoSurface(videoSurface, null)
                    vlcPlayer?.vlcVout?.attachViews(vlcVideoLayoutListener)
                    Log.d(TAG, "Surface available, attached to libVLC (w=$width, h=$height)")
                }
                override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                    vlcPlayer?.vlcVout?.detachViews()
                    videoSurface?.release()
                    videoSurface = null
                    return true
                }
                override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {}
            }

            if (binding.remoteVideoVlc.isAvailable) {
                videoSurface = Surface(binding.remoteVideoVlc.surfaceTexture)
                vlcPlayer?.vlcVout?.setVideoSurface(videoSurface, null)
                vlcPlayer?.vlcVout?.attachViews(vlcVideoLayoutListener)
                Log.d(TAG, "Surface already available — attached to libVLC")
            }

            vlcPlayer?.play()
            Log.d(TAG, "libVLC play called")
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up libVLC for RTSP preview: ${e.message}", e)
            stopVlcPlayer()
        }
    }

    fun stopVlcPlayer() {
        vlcPlayer?.apply {
            try {
                vlcVout?.detachViews()
                if (isPlaying) {
                    stop()
                    Log.d(TAG, "libVLC stopped")
                }
                release()
                Log.d(TAG, "libVLC player released")
            } catch (e: Exception) {
                Log.e(TAG, "Error releasing libVLC: ${e.message}", e)
            }
        }
        videoSurface?.release()
        videoSurface = null
        libVlc?.release()
        vlcPlayer = null
        libVlc = null
        isPreviewStreaming = false
        pendingVlcLayout = null
    }

    /**
     * Releases all video resources. Call in onDestroyView.
     */
    fun release(binding: IncomingCallDialogBinding) {
        stopVlcPlayer()
        releaseVideoViews(binding)
    }
}
