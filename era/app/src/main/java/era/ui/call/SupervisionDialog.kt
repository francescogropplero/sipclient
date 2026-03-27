package era.ui.call

import android.content.pm.ActivityInfo
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import era.EraApp
import era.R
import era.data.model.Contact
import era.managers.DoorControlManager
import era.managers.DoorControlResult
import era.utils.AppConstants
import era.utils.ToastUtils
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.interfaces.IVLCVout
import java.net.URLEncoder

/**
 * Full-screen dialog for RTSP supervision (live preview) of an intercom camera.
 * Plays the RTSP video stream with audio using libVLC.
 * Optionally shows an "Open Door" button if the contact has door control configured.
 *
 * Usage:
 *   SupervisionDialog.newInstance(contact).show(supportFragmentManager, SupervisionDialog.TAG)
 */
class SupervisionDialog : DialogFragment() {

    companion object {
        const val TAG = "SupervisionDialog"
        private const val ARG_RTSP_URL = "rtsp_url"
        private const val ARG_CONTACT_ALIAS = "contact_alias"
        private const val ARG_CONTACT_ID = "contact_id"

        fun newInstance(contact: Contact): SupervisionDialog {
            val fragment = SupervisionDialog()
            val args = Bundle().apply {
                putString(ARG_RTSP_URL, contact.videoStream)
                putString(ARG_CONTACT_ALIAS, contact.alias)
                putLong(ARG_CONTACT_ID, contact.id)
            }
            fragment.arguments = args
            return fragment
        }
    }

    private var rtspUrl: String? = null
    private var contactAlias: String? = null
    private var contactId: Long = 0

    private var libVlc: LibVLC? = null
    private var vlcPlayer: VlcMediaPlayer? = null
    private var videoSurface: Surface? = null

    private lateinit var textureView: TextureView
    private lateinit var videoContainer: FrameLayout
    private lateinit var tvTitle: TextView
    private lateinit var btnClose: FloatingActionButton
    private lateinit var btnOpenDoor: FloatingActionButton
    private lateinit var doorContainer: LinearLayout
    private lateinit var doorControlManager: DoorControlManager

    private val vlcVideoLayoutListener = IVLCVout.OnNewVideoLayoutListener {
            _, width, height, _, _, sarNum, sarDen ->
        val w = if (sarNum > 0 && sarDen > 0) width * sarNum / sarDen else width
        updateVideoAspectRatio(w, height)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, android.R.style.Theme_Light_NoTitleBar_Fullscreen)
        arguments?.let {
            rtspUrl = it.getString(ARG_RTSP_URL)
            contactAlias = it.getString(ARG_CONTACT_ALIAS)
            contactId = it.getLong(ARG_CONTACT_ID, 0)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_supervision, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        doorControlManager = DoorControlManager(requireContext())

        textureView = view.findViewById(R.id.supervision_video)
        videoContainer = view.findViewById(R.id.supervision_video_container)
        tvTitle = view.findViewById(R.id.tv_supervision_title)
        btnClose = view.findViewById(R.id.btn_supervision_close)
        btnOpenDoor = view.findViewById(R.id.btn_supervision_open_door)
        doorContainer = view.findViewById(R.id.fab_door_container)

        tvTitle.text = contactAlias ?: getString(R.string.supervision)

        btnClose.setOnClickListener { dismiss() }

        // Show open door button only if contact is a configured intercom
        val app = requireActivity().application as EraApp
        val contact = app.getContacts().find { it.id == contactId }
        if (contact != null && contact.type == AppConstants.VIDEO_MODE && hasValidDoorConfig(contact)) {
            doorContainer.visibility = View.VISIBLE
            btnOpenDoor.setOnClickListener { controlDoor(contact) }
        } else {
            doorContainer.visibility = View.GONE
        }

        // Start RTSP playback
        rtspUrl?.let { startRtspStream(it) }
            ?: run {
                ToastUtils.showError(requireContext(), getString(R.string.invalid_rtsp_url))
                dismiss()
            }
    }

    override fun onStart() {
        super.onStart()
        // Force landscape for the supervision overlay
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        dialog?.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStop() {
        super.onStop()
        // Restore free orientation when the dialog is gone
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onDestroyView() {
        stopVlcPlayer()
        super.onDestroyView()
    }

    /**
     * Starts playing the RTSP stream with video AND audio using libVLC.
     * Unlike IncomingCallDialog's preview (which uses --no-audio to preserve ringtone),
     * supervision mode plays full audio.
     */
    private fun startRtspStream(url: String) {
        stopVlcPlayer()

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

        // Note: NO --no-audio here — supervision needs audio
        val options = ArrayList<String>().apply {
            add("--no-video-title-show")
            add("--network-caching=300")
        }
        libVlc = LibVLC(requireContext(), options)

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
                    VlcMediaPlayer.Event.Opening -> Log.d(TAG, "VLC opening stream")
                    VlcMediaPlayer.Event.Playing -> Log.d(TAG, "VLC playing")
                    VlcMediaPlayer.Event.EncounteredError -> {
                        Log.e(TAG, "VLC playback error")
                        activity?.runOnUiThread {
                            ToastUtils.showError(requireContext(), getString(R.string.rtsp_stream_error))
                        }
                    }
                    else -> {}
                }
            }

            textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    videoSurface = Surface(st)
                    vlcPlayer?.vlcVout?.setVideoSurface(videoSurface, null)
                    vlcPlayer?.vlcVout?.attachViews(vlcVideoLayoutListener)
                    vlcPlayer?.play()
                    Log.d(TAG, "Surface available, VLC play started")
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    vlcPlayer?.vlcVout?.detachViews()
                    videoSurface?.release()
                    videoSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }

            // If surface already available
            if (textureView.isAvailable) {
                videoSurface = Surface(textureView.surfaceTexture)
                vlcPlayer?.vlcVout?.setVideoSurface(videoSurface, null)
                vlcPlayer?.vlcVout?.attachViews(vlcVideoLayoutListener)
                vlcPlayer?.play()
                Log.d(TAG, "Surface already available, VLC play started")
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error setting up VLC: ${e.message}", e)
            stopVlcPlayer()
            ToastUtils.showError(requireContext(), getString(R.string.rtsp_stream_error))
        }
    }

    private fun updateVideoAspectRatio(videoWidth: Int, videoHeight: Int) {
        if (videoWidth <= 0 || videoHeight <= 0) return

        videoContainer.post {
            val availW = videoContainer.width
            val availH = videoContainer.height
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

            val tvParams = textureView.layoutParams as FrameLayout.LayoutParams
            tvParams.width = finalWidth
            tvParams.height = finalHeight
            tvParams.gravity = android.view.Gravity.CENTER
            textureView.layoutParams = tvParams

            Log.d(TAG, "Video aspect: stream=${videoWidth}x${videoHeight}, rendered=${finalWidth}x${finalHeight}")
        }
    }

    private fun stopVlcPlayer() {
        vlcPlayer?.apply {
            try {
                // Detach views FIRST to prevent SIGABRT in JNISurfaceTexture
                vlcVout?.detachViews()

                if (isPlaying) stop()
                release()
            } catch (e: Exception) {
                Log.e(TAG, "Error releasing VLC: ${e.message}", e)
            }
        }
        videoSurface?.release()
        videoSurface = null
        libVlc?.release()
        vlcPlayer = null
        libVlc = null
    }

    private fun hasValidDoorConfig(contact: Contact): Boolean {
        if (contact.ip.isNullOrEmpty()) return false
        val isIpDoor = contact.brand == AppConstants.IPDOOR_BRAND
        return if (isIpDoor) {
            !contact.apiCode.isNullOrEmpty()
        } else {
            !contact.apiUsername.isNullOrEmpty() && !contact.apiPassword.isNullOrEmpty()
        }
    }

    private fun controlDoor(contact: Contact) {
        lifecycleScope.launch {
            try {
                btnOpenDoor.isEnabled = false
                val res: DoorControlResult = doorControlManager.triggerSwitch(contact)
                btnOpenDoor.isEnabled = true

                if (res.success) {
                    ToastUtils.showSuccess(requireContext(), getString(R.string.door_control_success))
                } else {
                    ToastUtils.showError(requireContext(), getString(R.string.door_control_failed, res.message ?: "Unknown error"))
                }
            } catch (e: Exception) {
                btnOpenDoor.isEnabled = true
                ToastUtils.showError(requireContext(), getString(R.string.door_open_error))
                Log.e(TAG, "Exception controlling door", e)
            }
        }
    }
}