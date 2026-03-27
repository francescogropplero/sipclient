package era.ui.call

import android.animation.AnimatorSet
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import era.EraApp
import era.R
import era.data.model.Contact
import era.databinding.IncomingCallDialogBinding
import era.managers.DoorControlManager
import era.managers.DoorControlResult
import era.utils.AnimationUtils
import era.utils.AppConstants
import era.utils.SipUtils
import era.utils.ToastUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.linphone.core.Call
import org.linphone.core.CallParams
import org.linphone.core.Factory
import org.linphone.core.MediaDirection

/**
 * Full-screen DialogFragment for incoming/outgoing calls.
 *
 * Orchestrates [CallVideoHelper] (video/RTSP) and [CallAudioHelper] (ringtone/speaker/mute/timer).
 * Uses [CallDialogState] enum for UI state transitions including end-call hero screens.
 */
class IncomingCallDialog : DialogFragment() {

    private var _binding: IncomingCallDialogBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: EraApp
    private lateinit var doorControlManager: DoorControlManager
    private lateinit var videoHelper: CallVideoHelper
    private lateinit var audioHelper: CallAudioHelper

    private var hangupTimeoutJob: Job? = null
    private var isOutgoingCall: Boolean = false
    private var isCameraEnabled: Boolean = true

    /** Current visual state of the dialog */
    private var currentDialogState: CallDialogState = CallDialogState.RINGING

    /** Animator for the ringing/breathing icon — cancelled on state change */
    private var iconAnimator: AnimatorSet? = null

    /** Timestamp when the dialog was created — used to detect ultra-short (error) calls */
    private var dialogCreatedAt: Long = 0L

    /** Whether the call was ever connected (to distinguish ended vs. error) */
    private var wasConnected: Boolean = false

    /** Cached caller name for end-state messages */
    private var callerDisplayName: String = ""

    /** Cached remote SIP address for "call again" */
    private var lastRemoteAddress: String? = null

    private val isSmartphone: Boolean
        get() = resources.configuration.smallestScreenWidthDp < 600

    private val isPortrait: Boolean
        get() = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** FAB size in dp for portrait smartphones (48dp) vs default (from dimens) */
    private val PORTRAIT_PHONE_FAB_SIZE_DP = 48
    private val PORTRAIT_PHONE_FAB_ICON_SIZE_DP = 22

    companion object {
        private const val TAG = "IncomingCallDialog"
        private const val HANGUP_TIMEOUT_MS = 5000L
        /** If a call releases in under this many ms without connecting, treat it as an error */
        private const val ERROR_CALL_THRESHOLD_MS = 800L
    }

    // ── Broadcast receiver ───────────────────────────────────────────────

    private val callStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.getStringExtra(AppConstants.CALL_STATE_KEY)?.let { state ->
                when (state) {
                    AppConstants.CALL_STATE_INCOMING -> {
                        transitionToState(CallDialogState.RINGING)
                        updateCallerInfo()
                        if (!isOutgoingCall) audioHelper.startRingtone()
                    }
                    AppConstants.CALL_STATE_EARLY_MEDIA -> {
                        updateCallerInfo()
                    }
                    AppConstants.CALL_STATE_STREAMS_RUNNING -> {
                        handleStreamsRunning()
                    }
                    AppConstants.CALL_STATE_CONNECTED -> {
                        handleConnected()
                    }
                    AppConstants.CALL_STATE_UPDATED_BY_REMOTE -> {
                        handleUpdatedByRemote()
                    }
                    AppConstants.CALL_STATE_RELEASED -> {
                        handleReleased(intent)
                    }
                    else -> {}
                }
            }
        }
    }

    // ── Lifecycle ────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, android.R.style.Theme_Light_NoTitleBar_Fullscreen)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        _binding = IncomingCallDialogBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        app = requireActivity().application as EraApp
        doorControlManager = DoorControlManager(requireContext())
        dialogCreatedAt = System.currentTimeMillis()

        videoHelper = CallVideoHelper(
            app = app,
            contextProvider = { requireContext() },
            isSmartphone = { isSmartphone }
        )
        audioHelper = CallAudioHelper(
            app = app,
            contextProvider = { requireContext() },
            scope = lifecycleScope
        )

        // Pre-set the remote video window ID
        binding.remoteVideoLinphone.let {
            app.core.nativeVideoWindowId = it
        }

        isOutgoingCall = arguments?.getBoolean("isOutgoing") == true

        // Hide door button by default
        binding.fabDoorContainer.visibility = View.GONE

        setupButtons()
        setupEndCallButtons()
        updateCallerInfo()

        LocalBroadcastManager.getInstance(requireContext())
            .registerReceiver(callStateReceiver, IntentFilter(AppConstants.CALL_STATE_ACTION))

        adaptLayoutForOrientation()

        if (isOutgoingCall) {
            transitionToState(CallDialogState.OUTGOING)
        } else {
            transitionToState(CallDialogState.RINGING)
        }

        syncWithCurrentCallState()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroyView() {
        audioHelper.release()
        videoHelper.release(binding)

        hangupTimeoutJob?.cancel()
        hangupTimeoutJob = null

        iconAnimator?.cancel()
        iconAnimator = null

        LocalBroadcastManager.getInstance(requireContext()).unregisterReceiver(callStateReceiver)

        _binding = null
        super.onDestroyView()
    }

    // ── Call state handlers ──────────────────────────────────────────────

    private fun handleStreamsRunning() {
        wasConnected = true
        videoHelper.stopVlcPlayer()
        videoHelper.resetVideoSize(binding.remoteVideoLinphone, binding)
        videoHelper.setupVideoViews(binding)

        val call = app.core.currentCall
        val videoEnabled = call?.currentParams?.isVideoEnabled == true
                || call?.remoteParams?.isVideoEnabled == true
        val shouldLayoutAsVideo = videoEnabled || isIntercom()

        if (shouldLayoutAsVideo) {
            videoHelper.setVideoContainerVisible(binding, true)
            videoHelper.adjustHeaderMarginsForVideo(binding, true)

            if (isCameraEnabled) {
                binding.localPreview.visibility = View.VISIBLE
                app.core.nativePreviewWindowId = binding.localPreview
                videoHelper.applyLocalPreviewRotation(binding)
            }

            app.core.isVideoDisplayEnabled = true

            val remoteSending = call?.let { videoHelper.isRemoteSendingVideo(it) } == true
            if (remoteSending) {
                app.core.nativeVideoWindowId = binding.remoteVideoLinphone
            } else {
                app.core.nativeVideoWindowId = null
                videoHelper.clearRemoteVideoSurface(binding)
            }
        } else {
            videoHelper.setVideoContainerVisible(binding, false)
            videoHelper.adjustHeaderMarginsForVideo(binding, false)
        }

        if (videoEnabled) {
            lifecycleScope.launch(Dispatchers.Main) {
                delay(300)
                val videoDef = call?.currentParams?.receivedVideoDefinition
                    ?: call?.currentParams?.sentVideoDefinition
                if (videoDef != null && videoDef.width > 0 && videoDef.height > 0) {
                    videoHelper.updateVideoAspectRatio(binding.remoteVideoLinphone, binding, videoDef.width, videoDef.height)
                    Log.d(TAG, "Linphone video size: ${videoDef.width}x${videoDef.height}")
                } else {
                    delay(1000)
                    val vd2 = call?.currentParams?.receivedVideoDefinition
                    if (vd2 != null && vd2.width > 0 && vd2.height > 0) {
                        videoHelper.updateVideoAspectRatio(binding.remoteVideoLinphone, binding, vd2.width, vd2.height)
                    }
                }

                val sentDef = call?.currentParams?.sentVideoDefinition
                if (sentDef != null && sentDef.width > 0 && sentDef.height > 0) {
                    videoHelper.updateLocalPreviewAspectRatio(binding, sentDef.width, sentDef.height)
                    Log.d(TAG, "Local preview size from sentDef: ${sentDef.width}x${sentDef.height}")
                }
            }
        }
    }

    private fun handleConnected() {
        audioHelper.stopRingtone()
        wasConnected = true
        val call = app.core.currentCall

        transitionToState(CallDialogState.IN_CALL)
        updateCallerInfo()
        call?.let {
            binding.tvSeparator2.visibility = View.VISIBLE
            audioHelper.startCallTimer(it, binding.tvCallTime)
        }

        val videoEnabled = call?.currentParams?.isVideoEnabled == true
                || call?.remoteParams?.isVideoEnabled == true
        if (call != null && (videoEnabled || isIntercom())) {
            if (isOutgoingCall) {
                videoHelper.enableCamera(call, binding)
                isCameraEnabled = true
            } else {
                isCameraEnabled = true
                updateCameraButtonAppearance()
                binding.localPreview.visibility = View.VISIBLE
                app.core.nativePreviewWindowId = binding.localPreview
                videoHelper.applyLocalPreviewRotation(binding)
            }
        }
    }

    private fun handleUpdatedByRemote() {
        val call = app.core.currentCall ?: return
        val remoteWantsVideo = call.remoteParams?.isVideoEnabled == true
        val remoteSending = videoHelper.isRemoteSendingVideo(call)

        Log.d(TAG, "UpdatedByRemote: remoteWantsVideo=$remoteWantsVideo, " +
                "remoteSending=$remoteSending, isCameraEnabled=$isCameraEnabled")

        if (remoteWantsVideo) {
            val params = app.core.createCallParams(call)
            params?.isVideoEnabled = true
            params?.videoDirection = if (isCameraEnabled) MediaDirection.SendRecv else MediaDirection.RecvOnly
            call.acceptUpdate(params)

            videoHelper.setVideoContainerVisible(binding, true)
            videoHelper.adjustHeaderMarginsForVideo(binding, true)
            app.core.isVideoDisplayEnabled = true
            app.core.isVideoCaptureEnabled = true

            if (remoteSending) {
                app.core.nativeVideoWindowId = binding.remoteVideoLinphone
                Log.d(TAG, "Accepted remote video update — remote is sending")
            } else {
                if (isCameraEnabled) {
                    binding.localPreview.visibility = View.VISIBLE
                    app.core.nativePreviewWindowId = binding.localPreview
                    videoHelper.applyLocalPreviewRotation(binding)
                }
                Log.d(TAG, "Accepted remote video-upgrade request — remote RecvOnly")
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
            videoHelper.clearRemoteVideoSurface(binding)

            if (!isCameraEnabled) {
                videoHelper.setVideoContainerVisible(binding, false)
                videoHelper.adjustHeaderMarginsForVideo(binding, false)
            }

            Log.d(TAG, "Accepted remote video-off update (our camera=$isCameraEnabled)")
        }
    }

    private fun handleReleased(intent: Intent) {
        hangupTimeoutJob?.cancel()
        hangupTimeoutJob = null

        audioHelper.release()
        videoHelper.setVideoContainerVisible(binding, false)
        videoHelper.releaseVideoViews(binding)
        audioHelper.resetState()

        val endReason = intent.getStringExtra(AppConstants.CALL_END_REASON_KEY)
        val callDurationMs = intent.getLongExtra("call_duration_ms", 0L)
        if (callDurationMs > 0) wasConnected = true
        val elapsed = System.currentTimeMillis() - dialogCreatedAt
        val endState = determineEndState(endReason, elapsed)

        transitionToState(endState)
    }

    // ── Sync with current call state ─────────────────────────────────────

    private fun syncWithCurrentCallState() {
        val call = app.core.currentCall ?: return
        when (call.state) {
            Call.State.Connected, Call.State.StreamsRunning, Call.State.Updating,
            Call.State.UpdatedByRemote -> {
                audioHelper.stopRingtone()
                wasConnected = true
                transitionToState(CallDialogState.IN_CALL)
                updateCallerInfo()
                binding.tvSeparator2.visibility = View.VISIBLE
                audioHelper.startCallTimer(call, binding.tvCallTime)
                videoHelper.setupVideoViews(binding)

                val videoEnabled = call.currentParams?.isVideoEnabled == true
                        || call.remoteParams?.isVideoEnabled == true
                val shouldLayoutAsVideo = videoEnabled || isIntercom()

                if (shouldLayoutAsVideo) {
                    videoHelper.setVideoContainerVisible(binding, true)
                    videoHelper.adjustHeaderMarginsForVideo(binding, true)
                    if (isCameraEnabled) {
                        binding.localPreview.visibility = View.VISIBLE
                        app.core.nativePreviewWindowId = binding.localPreview
                        videoHelper.applyLocalPreviewRotation(binding)
                    }
                    app.core.isVideoDisplayEnabled = true
                    if (videoHelper.isRemoteSendingVideo(call)) {
                        app.core.nativeVideoWindowId = binding.remoteVideoLinphone
                    }
                }

                Log.d(TAG, "syncWithCurrentCallState: call already in ${call.state}")
            }
            Call.State.OutgoingRinging, Call.State.OutgoingProgress,
            Call.State.OutgoingInit, Call.State.OutgoingEarlyMedia -> {
                transitionToState(CallDialogState.OUTGOING)
                updateCallerInfo()
            }
            Call.State.IncomingReceived, Call.State.IncomingEarlyMedia -> {
                // Default ringing UI — already shown
            }
            else -> {}
        }
    }

    // ── State transition engine ──────────────────────────────────────────

    private fun transitionToState(newState: CallDialogState) {
        val previousState = currentDialogState
        currentDialogState = newState
        Log.d(TAG, "State transition: $previousState -> $newState")

        iconAnimator?.cancel()
        iconAnimator = null

        if (newState.isEndState) {
            showEndCallOverlay(newState)
            return
        }

        binding.callContentLayout.visibility = View.VISIBLE
        binding.endCallOverlay.visibility = View.GONE

        when (newState) {
            CallDialogState.RINGING -> {
                showRingingUI()
                showCallStatusIcon(R.drawable.ring_volume_24px, ringing = true)
                updateStatusText(getString(R.string.call_status_ringing))
            }
            CallDialogState.OUTGOING -> {
                showOutgoingUI()
                showCallStatusIcon(R.drawable.call_24px, ringing = false)
                updateStatusText(getString(R.string.call_status_calling))
            }
            CallDialogState.IN_CALL -> {
                showInCallUI()
                hideCallStatusIcon()
                updateStatusText(getString(R.string.call_status_in_call))
            }
            else -> {}
        }
    }

    private fun determineEndState(reason: String?, elapsedMs: Long): CallDialogState {
        if (wasConnected && reason == AppConstants.CALL_STATE_ENDED) {
            return CallDialogState.ENDED_NORMAL
        }
        if (!wasConnected && elapsedMs < ERROR_CALL_THRESHOLD_MS) {
            return CallDialogState.ENDED_ERROR
        }
        return when (reason) {
            AppConstants.CALL_STATE_DECLINED -> CallDialogState.ENDED_BUSY
            AppConstants.CALL_STATE_CANCELLED -> CallDialogState.ENDED_NO_ANSWER
            AppConstants.CALL_STATE_MISSED -> CallDialogState.ENDED_MISSED
            AppConstants.CALL_STATE_ERROR -> CallDialogState.ENDED_ERROR
            AppConstants.CALL_STATE_ENDED -> CallDialogState.ENDED_NORMAL
            else -> if (!wasConnected && isOutgoingCall) CallDialogState.ENDED_NO_ANSWER
                    else if (!wasConnected) CallDialogState.ENDED_MISSED
                    else CallDialogState.ENDED_NORMAL
        }
    }

    // ── Status icon animations ───────────────────────────────────────────

    private fun showCallStatusIcon(drawableRes: Int, ringing: Boolean) {
        binding.ivCallStateIcon.setImageResource(drawableRes)
        binding.ivCallStateIcon.visibility = View.VISIBLE

        iconAnimator = if (ringing) {
            AnimationUtils.pulseRing(binding.ivCallStateIcon)
        } else {
            AnimationUtils.breathe(binding.ivCallStateIcon)
        }
    }

    private fun hideCallStatusIcon() {
        iconAnimator?.cancel()
        iconAnimator = null
        binding.ivCallStateIcon.apply {
            visibility = View.GONE
            scaleX = 1f
            scaleY = 1f
            rotation = 0f
            alpha = 1f
        }
    }

    private fun updateStatusText(text: String) {
        binding.tvCallStatus.text = text
        binding.tvCallStatus.visibility = View.VISIBLE
        binding.tvSeparator1.visibility = View.VISIBLE
    }

    // ── End call overlay ─────────────────────────────────────────────────

    private fun showEndCallOverlay(state: CallDialogState) {
        binding.callContentLayout.visibility = View.GONE
        binding.endCallOverlay.visibility = View.VISIBLE

        val name = callerDisplayName.ifBlank { getString(R.string.unknown) }

        val iconRes = when (state) {
            CallDialogState.ENDED_BUSY -> R.drawable.phone_disabled_24px
            CallDialogState.ENDED_NO_ANSWER -> R.drawable.phone_missed_24px
            CallDialogState.ENDED_MISSED -> R.drawable.phone_missed_24px
            CallDialogState.ENDED_ERROR -> R.drawable.error_outline_24px
            else -> R.drawable.call_end_24px
        }
        binding.ivEndIcon.setImageResource(iconRes)

        if (state == CallDialogState.ENDED_NORMAL) {
            binding.ivEndIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.call_ringing_icon))
        } else if (state == CallDialogState.ENDED_MISSED) {
            binding.ivEndIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.fab_refuse))
        }

        binding.tvEndTitle.text = when (state) {
            CallDialogState.ENDED_BUSY -> getString(R.string.call_status_busy, name)
            CallDialogState.ENDED_NO_ANSWER -> getString(R.string.call_status_no_answer, name)
            CallDialogState.ENDED_MISSED -> getString(R.string.call_status_missed, name)
            CallDialogState.ENDED_ERROR -> getString(R.string.call_status_error)
            else -> getString(R.string.call_status_ended)
        }

        binding.tvEndSubtitle.text = when (state) {
            CallDialogState.ENDED_BUSY -> getString(R.string.call_end_busy_detail)
            CallDialogState.ENDED_NO_ANSWER -> getString(R.string.call_end_no_answer_detail)
            CallDialogState.ENDED_MISSED -> getString(R.string.call_end_missed_detail)
            CallDialogState.ENDED_ERROR -> getString(R.string.call_end_error_detail)
            else -> getString(R.string.call_end_normal_detail)
        }

        binding.btnCallAgain.visibility =
            if (lastRemoteAddress != null) View.VISIBLE else View.GONE

        AnimationUtils.scaleIn(binding.ivEndIcon, delay = 0)
        AnimationUtils.fadeUp(binding.tvEndTitle, delay = 150, translateDp = 20f)
        AnimationUtils.fadeUp(binding.tvEndSubtitle, delay = 250, translateDp = 20f)
        AnimationUtils.fadeUp(binding.btnBackToHome, delay = 400, translateDp = 15f)
        if (binding.btnCallAgain.visibility == View.VISIBLE) {
            AnimationUtils.fadeUp(binding.btnCallAgain, delay = 450, translateDp = 15f)
        }
    }

    // ── Button setup ─────────────────────────────────────────────────────

    private fun setupButtons() {
        binding.fabAnswer.setOnClickListener {
            try {
                audioHelper.stopRingtone()
                val call = app.core.currentCall
                if (call != null) {
                    val params = app.core.createCallParams(call)
                    params?.isVideoEnabled = true
                    params?.videoDirection = MediaDirection.SendRecv
                    call.acceptWithParams(params)
                    Log.d(TAG, "Call accepted with video SendRecv")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to accept call: ${e.message}")
            }
        }

        binding.fabRefuse.setOnClickListener {
            try {
                audioHelper.stopRingtone()
                videoHelper.stopVlcPlayer()
                terminateCallWithTimeout()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to refuse call: ${e.message}")
            }
        }

        binding.fabHangup.setOnClickListener {
            try {
                audioHelper.stopCallTimer()
                videoHelper.stopVlcPlayer()
                terminateCallWithTimeout()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to hang up call: ${e.message}")
            }
        }

        binding.fabDoor.setOnClickListener { controlDoor() }
        binding.fabMute.setOnClickListener { audioHelper.toggleMicrophone(binding) }
        binding.fabSpeaker.setOnClickListener { audioHelper.toggleSpeaker(binding) }
        binding.fabCamera.setOnClickListener { toggleCamera() }
    }

    private fun setupEndCallButtons() {
        binding.btnBackToHome.setOnClickListener { dismiss() }

        binding.btnCallAgain.setOnClickListener {
            val address = lastRemoteAddress
            if (address == null) {
                dismiss()
                return@setOnClickListener
            }

            try {
                val sipAddress = Factory.instance().createAddress(address)
                if (sipAddress == null) {
                    ToastUtils.showError(requireContext(), getString(R.string.invalid_sip))
                    dismiss()
                    return@setOnClickListener
                }

                val params: CallParams? = app.core.createCallParams(null)
                params?.isMicEnabled = true
                params?.isVideoEnabled = true
                params?.videoDirection = MediaDirection.SendRecv

                if (params != null) {
                    app.core.inviteAddressWithParams(sipAddress, params)
                } else {
                    app.core.inviteAddress(sipAddress)
                }

                val intent = Intent(AppConstants.CALL_STATE_ACTION)
                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_OUTGOING)
                LocalBroadcastManager.getInstance(requireContext()).sendBroadcast(intent)

                wasConnected = false
                dialogCreatedAt = System.currentTimeMillis()
                isOutgoingCall = true
                transitionToState(CallDialogState.OUTGOING)
                updateCallerInfo()
            } catch (e: Exception) {
                Log.e(TAG, "Error re-calling: ${e.message}", e)
                ToastUtils.showError(requireContext(), getString(R.string.door_open_error))
                dismiss()
            }
        }
    }

    private fun terminateCallWithTimeout() {
        app.close_call()

        hangupTimeoutJob?.cancel()
        hangupTimeoutJob = lifecycleScope.launch(Dispatchers.Main) {
            delay(HANGUP_TIMEOUT_MS)

            Log.w(TAG, "Hangup timeout reached — forcing cleanup")
            try {
                app.core.currentCall?.let { call ->
                    Log.w(TAG, "Force-terminating lingering call in state: ${call.state}")
                    call.terminate()
                }
                app.core.terminateAllCalls()
            } catch (e: Exception) {
                Log.e(TAG, "Error during force-terminate: ${e.message}")
            }

            delay(500)

            if (isAdded && !isStateSaved) {
                Log.w(TAG, "Force-dismissing dialog after timeout")
                audioHelper.release()
                videoHelper.setVideoContainerVisible(binding, false)
                videoHelper.releaseVideoViews(binding)
                transitionToState(CallDialogState.ENDED_ERROR)
            }
        }
    }

    // ── Camera toggle ────────────────────────────────────────────────────

    private fun toggleCamera() {
        if (ContextCompat.checkSelfPermission(requireContext(), android.Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) {
            ToastUtils.showError(requireContext(), "Camera permission not granted")
            return
        }

        val call = app.core.currentCall ?: return
        isCameraEnabled = !isCameraEnabled

        if (isCameraEnabled) {
            videoHelper.enableCamera(call, binding)

            lifecycleScope.launch(Dispatchers.Main) {
                delay(500)
                val sentDef = call.currentParams?.sentVideoDefinition
                if (sentDef != null && sentDef.width > 0 && sentDef.height > 0) {
                    videoHelper.updateLocalPreviewAspectRatio(binding, sentDef.width, sentDef.height)
                }
            }

            Log.d(TAG, "Camera re-enabled")
        } else {
            val params = app.core.createCallParams(call)
            params?.isVideoEnabled = true
            params?.videoDirection = MediaDirection.RecvOnly
            call.update(params)

            app.core.nativePreviewWindowId = null
            binding.localPreview.visibility = View.GONE

            Log.d(TAG, "Camera disabled")
        }

        updateCameraButtonAppearance()
    }

    private fun updateCameraButtonAppearance() {
        if (isCameraEnabled) {
            binding.fabCamera.setImageResource(R.drawable.videocam_24px)
            binding.fabCamera.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.fab_toggle_active))
            binding.labelCamera.text = getString(R.string.camera_on)
        } else {
            binding.fabCamera.setImageResource(R.drawable.videocam_off_24px)
            binding.fabCamera.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.fab_toggle_inactive))
            binding.labelCamera.text = getString(R.string.camera_off)
        }
    }

    // ── UI state configurations ──────────────────────────────────────────

    private fun showRingingUI() {
        binding.fabAnswerContainer.visibility = View.VISIBLE
        binding.fabRefuseContainer.visibility = View.VISIBLE
        binding.fabHangupContainer.visibility = View.GONE
        binding.fabMuteContainer.visibility = View.GONE
        binding.fabSpeakerContainer.visibility = View.GONE
        binding.fabCameraContainer.visibility = View.GONE
        binding.fabDoorContainer.visibility = if (isIntercom()) View.VISIBLE else View.GONE

        val call = app.core.currentCall ?: return
        videoHelper.adjustHeaderMarginsForVideo(binding, call.remoteParams?.isVideoEnabled ?: false)
    }

    private fun showOutgoingUI() {
        showRingingUI()
        binding.fabAnswerContainer.visibility = View.GONE
        binding.fabRefuseContainer.visibility = View.GONE
        binding.fabDoorContainer.visibility = View.GONE
        binding.fabHangupContainer.visibility = View.VISIBLE
        binding.fabCameraContainer.visibility = View.GONE
    }

    private fun showInCallUI() {
        binding.fabAnswerContainer.visibility = View.GONE
        binding.fabRefuseContainer.visibility = View.GONE

        val call = app.core.currentCall
        val videoAvailable = call?.currentParams?.isVideoEnabled == true
                || call?.remoteParams?.isVideoEnabled == true
                || isIntercom()
        val micAvailable = call?.currentParams?.isMicEnabled != false

        binding.fabHangupContainer.visibility = View.VISIBLE
        binding.fabMuteContainer.visibility = View.VISIBLE
        binding.fabSpeakerContainer.visibility = View.VISIBLE
        binding.fabCameraContainer.visibility = if (videoAvailable) View.VISIBLE else View.GONE
        binding.fabDoorContainer.visibility = if (isIntercom()) View.VISIBLE else View.GONE

        binding.fabMute.isEnabled = micAvailable
        binding.fabMute.alpha = if (micAvailable) 1.0f else 0.5f

        updateCameraButtonAppearance()
        audioHelper.updateMuteButtonAppearance(binding)
        audioHelper.updateSpeakerButtonAppearance(binding)

        if (call == null) return
        videoHelper.adjustHeaderMarginsForVideo(binding, call.currentParams.isVideoEnabled)
    }

    // ── Orientation adaptation ─────────────────────────────────────────────

    private fun adaptLayoutForOrientation() {
        if (isSmartphone && isPortrait) {
            // Shrink FABs to fit 5 buttons in portrait
            val density = resources.displayMetrics.density
            val fabSizePx = (PORTRAIT_PHONE_FAB_SIZE_DP * density).toInt()
            val iconSizePx = (PORTRAIT_PHONE_FAB_ICON_SIZE_DP * density).toInt()
            resizeAllFabs(fabSizePx, iconSizePx)

            // Reduce button bar padding
            binding.buttonsContainer.setPadding(
                (4 * density).toInt(),
                (8 * density).toInt(),
                (4 * density).toInt(),
                (16 * density).toInt()
            )

            // Adjust local preview for portrait (taller than wide)
            val previewParams = binding.localPreview.layoutParams as android.widget.FrameLayout.LayoutParams
            previewParams.width = (100 * density).toInt()
            previewParams.height = (130 * density).toInt()
            binding.localPreview.layoutParams = previewParams
        } else {
            // Restore default sizes from dimens
            val fabSizePx = resources.getDimensionPixelSize(R.dimen.fab_call_size)
            val iconSizePx = resources.getDimensionPixelSize(R.dimen.fab_call_icon_size)
            resizeAllFabs(fabSizePx, iconSizePx)

            val density = resources.displayMetrics.density
            binding.buttonsContainer.setPadding(
                (8 * density).toInt(),
                (12 * density).toInt(),
                (8 * density).toInt(),
                (28 * density).toInt()
            )

            // Default landscape preview size
            val previewParams = binding.localPreview.layoutParams as android.widget.FrameLayout.LayoutParams
            previewParams.width = (160 * density).toInt()
            previewParams.height = (120 * density).toInt()
            binding.localPreview.layoutParams = previewParams
        }

        // Re-apply header margins if in a video call
        val call = app.core.currentCall
        val hasVideo = call?.currentParams?.isVideoEnabled == true
                || call?.remoteParams?.isVideoEnabled == true
                || isIntercom()
        if (currentDialogState == CallDialogState.IN_CALL && hasVideo) {
            videoHelper.adjustHeaderMarginsForVideo(binding, true)
        }
    }

    private fun resizeAllFabs(sizePx: Int, iconSizePx: Int) {
        val fabs = listOf(
            binding.fabAnswer, binding.fabRefuse, binding.fabHangup,
            binding.fabMute, binding.fabSpeaker, binding.fabCamera, binding.fabDoor
        )
        for (fab in fabs) {
            fab.customSize = sizePx
            fab.setMaxImageSize(iconSizePx)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (_binding == null) return

        adaptLayoutForOrientation()

        // Re-apply current state's button visibility (rotation doesn't preserve it)
        when (currentDialogState) {
            CallDialogState.RINGING -> showRingingUI()
            CallDialogState.OUTGOING -> showOutgoingUI()
            CallDialogState.IN_CALL -> showInCallUI()
            else -> {}
        }

        // Update Linphone device rotation for correct video rendering
        videoHelper.updateLinphoneDeviceRotation()
        videoHelper.applyLocalPreviewRotation(binding)

        Log.d(TAG, "Configuration changed: orientation=${
            if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) "portrait" else "landscape"
        }")
    }

    // ── Caller info ──────────────────────────────────────────────────────

    private fun updateCallerInfo() {
        val call = app.core.currentCall ?: return
        val contactList = app.getContacts()
        val remoteAddress = call.remoteAddress.asStringUriOnly()
        val userPart = SipUtils.getSipUserPart(remoteAddress)

        lastRemoteAddress = remoteAddress

        val isP2P = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

        val existingContact = if (isP2P) {
            val remoteDomain = SipUtils.getSipDomain(remoteAddress)
            contactList.find { it.ip == remoteDomain }
        } else {
            contactList.find { it.endpoint == userPart }
        }
        Log.d(TAG, "Contact found: ${existingContact != null}, Video stream: ${existingContact?.videoStream}")

        if (existingContact != null) {
            binding.tvCallerId.text = existingContact.alias
            binding.tvAlias.text = if (isP2P) existingContact.ip else existingContact.endpoint
            callerDisplayName = existingContact.alias

            binding.fabDoorContainer.visibility = if (isIntercom()) View.VISIBLE else View.GONE

            if (call.state == Call.State.IncomingReceived && existingContact.type == AppConstants.VIDEO_MODE) {
                if (!existingContact.videoStream.isNullOrEmpty()) {
                    Log.d(TAG, "Intercom with RTSP URL, starting preview: ${existingContact.videoStream}")
                    videoHelper.startRtspPreview(binding, existingContact.videoStream)
                } else if (call.remoteParams?.isVideoEnabled == true) {
                    Log.d(TAG, "Intercom without RTSP URL, accepting early media")
                    call.acceptEarlyMedia()
                    videoHelper.setupVideoViews(binding)
                }
            }
        } else {
            val displayName = call.remoteAddress.displayName ?: call.remoteAddress.username ?: getString(R.string.unknown)
            binding.tvCallerId.text = displayName
            binding.tvAlias.text = remoteAddress
            callerDisplayName = displayName
            binding.fabDoorContainer.visibility = View.GONE
        }
    }

    // ── Intercom detection ───────────────────────────────────────────────

    private fun isIntercom(): Boolean {
        val call = app.core.currentCall ?: return false
        val contactList = app.getContacts()
        val remoteAddress = call.remoteAddress.asStringUriOnly()
        val userPart = SipUtils.getSipUserPart(remoteAddress)

        val isP2P = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

        val contact = if (isP2P) {
            val remoteDomain = SipUtils.getSipDomain(remoteAddress)
            contactList.find { it.ip == remoteDomain && it.type == AppConstants.VIDEO_MODE }
        } else {
            contactList.find {
                (it.endpoint == userPart || it.alias == userPart) && it.type == AppConstants.VIDEO_MODE
            }
        }

        return contact != null
    }

    // ── Door control ─────────────────────────────────────────────────────

    private fun controlDoor() {
        lifecycleScope.launch {
            try {
                val call = app.core.currentCall
                if (call == null) {
                    ToastUtils.showError(requireContext(), getString(R.string.no_active_call))
                    return@launch
                }

                val contactList = app.getContacts()
                val remoteAddress = call.remoteAddress.asStringUriOnly()
                val userPart = SipUtils.getSipUserPart(remoteAddress)

                val contact = contactList.find {
                    (it.endpoint == userPart || it.alias == userPart) && it.type == AppConstants.VIDEO_MODE
                }

                if (contact == null) {
                    ToastUtils.showError(requireContext(), getString(R.string.contact_not_found))
                    Log.w(TAG, "No contact found for endpoint: $userPart")
                    return@launch
                }

                if (!validateApiCredentials(contact)) return@launch

                binding.fabDoor.isEnabled = false
                val res: DoorControlResult = doorControlManager.triggerSwitch(contact)
                binding.fabDoor.isEnabled = true

                if (res.success) {
                    ToastUtils.showSuccess(requireContext(), getString(R.string.door_control_success))
                } else {
                    ToastUtils.showError(requireContext(), getString(R.string.door_control_failed, res.message ?: "Unknown error"))
                    Log.e(TAG, "Door action failed: ${res.message}")
                }
            } catch (e: Exception) {
                binding.fabDoor.isEnabled = true
                ToastUtils.showError(requireContext(), getString(R.string.door_open_error))
                Log.e(TAG, "Exception controlling door", e)
            }
        }
    }

    private fun validateApiCredentials(contact: Contact): Boolean {
        val isIpDoor = contact.brand == AppConstants.IPDOOR_BRAND
        val missingFields = mutableListOf<String>()

        if (contact.ip.isNullOrEmpty()) missingFields.add("ip")

        if (!isIpDoor) {
            if (contact.apiUsername.isNullOrEmpty()) missingFields.add("apiUsername")
            if (contact.apiPassword.isNullOrEmpty()) missingFields.add("apiPassword")
        } else {
            if (contact.apiCode.isNullOrEmpty()) missingFields.add("apiCode")
        }

        if (contact.brand.isNullOrEmpty()) missingFields.add("brand")

        if (missingFields.isNotEmpty()) {
            ToastUtils.showError(requireContext(), getString(R.string.door_control_not_configured))
            Log.w(TAG, "Contact '${contact.alias}' missing API credentials: ${missingFields.joinToString()}")
            return false
        }
        return true
    }
}
