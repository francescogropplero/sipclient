package era.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import era.utils.AppConstants
import org.linphone.core.Call
import java.util.concurrent.ConcurrentHashMap

@Entity(tableName = "call_logs")
data class CallLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val direction: String,
    val remoteAddress: String,
    val alias: String?,
    val startTime: Long,
    val duration: Int = 0,
    val status: String = "ongoing"
) {
    companion object {
        val pendingUpdates = ConcurrentHashMap<Long, CallLog>() // key = startTime

        /**
         * Populates a [CallLog] object from a given [Call] instance.
         *
         * This function extracts relevant information from the [Call] such as its direction,
         * remote address, display name (alias), and initial status based on the call's state.
         * The resulting [CallLog] is initialized with the current system time as startTime
         * and a duration of 0.
         *
         * @param call The [Call] instance from which to populate the call log.
         * @return A [CallLog] object containing direction, remote address, alias, start time,
         *         duration, and initial status.
         *
         * @see mapCallStateToStatus
         */
        fun populateFields(call: Call): CallLog {
            val direction = if (call.dir == Call.Dir.Incoming) AppConstants.CALL_STATE_INCOMING else AppConstants.CALL_STATE_OUTGOING

            val remoteAddress = call.remoteAddress?.username
                ?: call.remoteAddress?.asStringUriOnly()
                ?: "unknown"

            val alias = call.remoteAddress?.displayName

            val initialStatus = mapCallStateToStatus(call.state)

            return CallLog(
                direction = direction,
                remoteAddress = remoteAddress,
                alias = alias,
                startTime = System.currentTimeMillis(),
                duration = 0,
                status = initialStatus
            )
        }

        /**
         * Maps a [Call.State] to a human-readable status string for the call log.
         *
         * This function converts various internal call states into descriptive strings such as:
         * "dialing", "ringing", "connected", "released", "error", or "ongoing".
         *
         * @param state The current state of the [Call] to map.
         * @return A [String] representing the human-readable status of the call.
         */
        fun mapCallStateToStatus(state: Call.State): String {
            return when (state) {
                Call.State.OutgoingRinging -> AppConstants.CALL_STATE_DIALING
                Call.State.OutgoingInit -> AppConstants.CALL_STATE_DIALING
                Call.State.OutgoingProgress -> AppConstants.CALL_STATE_DIALING
                Call.State.IncomingReceived -> AppConstants.CALL_STATE_RINGING
                Call.State.StreamsRunning, Call.State.Connected -> AppConstants.CALL_STATE_CONNECTED
                Call.State.Released -> AppConstants.CALL_STATE_RELEASED
                Call.State.Error -> AppConstants.CALL_STATE_ERROR
                else -> AppConstants.CALL_STATE_ONGOING
            }
        }
    }
}