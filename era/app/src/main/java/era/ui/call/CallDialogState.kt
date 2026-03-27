package era.ui.call

import era.R

/**
 * Represents the visual state of the IncomingCallDialog.
 * Each state defines what UI elements are visible and what status text is shown.
 */
enum class CallDialogState {
    /** Incoming call ringing — shows answer/refuse buttons, animated phone icon */
    RINGING,

    /** Outgoing call dialing — shows hangup button, pulse animation */
    OUTGOING,

    /** Call connected, streams running — shows in-call controls */
    IN_CALL,

    /** Call ended normally (both sides hung up after a conversation) */
    ENDED_NORMAL,

    /** Remote side declined / is busy */
    ENDED_BUSY,

    /** No answer — outgoing call timed out, remote didn't pick up */
    ENDED_NO_ANSWER,

    /** Missed — incoming call that the local user didn't answer */
    ENDED_MISSED,

    /** Server/network error — call dropped almost immediately */
    ENDED_ERROR;

    /** Whether this state represents a terminal (call-over) state */
    val isEndState: Boolean
        get() = this == ENDED_NORMAL || this == ENDED_BUSY ||
                this == ENDED_NO_ANSWER || this == ENDED_MISSED || this == ENDED_ERROR

    /** String resource for the status label shown below the caller info */
    fun getStatusStringRes(): Int = when (this) {
        RINGING -> R.string.call_status_ringing
        OUTGOING -> R.string.call_status_calling
        IN_CALL -> R.string.call_status_in_call
        ENDED_NORMAL -> R.string.call_status_ended
        ENDED_BUSY -> R.string.call_status_busy
        ENDED_NO_ANSWER -> R.string.call_status_no_answer
        ENDED_MISSED -> R.string.call_status_missed
        ENDED_ERROR -> R.string.call_status_error
    }
}
