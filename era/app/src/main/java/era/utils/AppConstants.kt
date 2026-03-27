package era.utils

/**
 * Holds constant values for broadcast actions used across the app.
 */
class AppConstants {
    companion object {
            const val SIP_MODE = "SIP"
            const val VIDEO_MODE = "VIDEO"
            const val P2P_MODE = "P2P"

            /**
             * Default port: 5060
             */
            const val APP_DEFAULT_PORT = "5060"
            const val CONNECTION_MODE_P2P = "connection_mode_p2p"
            const val TECHNICIAN_ACTIVE_MODE = "technician_mode_active"
            const val CONTACT_SECTION_ACTIVE = "contacts_section_active"

            // Array used for drop down when managing a contact
            val INTERCOM_BRANDS = arrayOf("Akuvox", "2N", "IpDoor", "Hikvision", "Doorbird")

            // Akuvox
            const val AKUVOX_BRAND = "Akuvox"
            const val AKUVOX_API_URL = "{{ip}}/fcgi/OpenDoor?action=OpenDoor&DoorNum={{switchNumber}}"
            const val AKUVOX_ACTION = "OpenDoor"

            // 2N
            const val TWO_N_BRAND = "2N"
            const val TWO_N_API_URL = "{{ip}}/api/switch/ctrl?switch={{switchNumber}}&action=on"
            const val TWO_N_ACTION = "trigger"

            // IpDoor
            const val IPDOOR_BRAND = "IpDoor"
            const val IPDOOR_API_URL = "{{ip}}:8001/virtual-input/{{apiCode}}"

            // Hikvision
            const val HIKVISION_BRAND = "Hikvision"
            const val HIKVISION_API_URL = "{{ip}}:80/ISAPI/AccessControl/RemoteControl/door/{{switchNumber}}"

            // DoorBird
            const val DOORBIRD_BRAND = "Doorbird"
            const val DOORBIRD_API_URL = "{{ip}}/bha-api/open-door.cgi?r={{switchNumber}}"

            // SIP Account Data
            const val SIP_USERNAME = "sip_username"
            const val SIP_PASSWORD = "sip_password"
            const val SIP_SERVER = "sip_server"
            const val SIP_PORT = "sip_port"

            // P2P Account Data
            const val P2P_ENDPOINT = "p2p_endpoint"
            const val P2P_URL = "p2p_url"
            const val P2P_PORT = "p2p_port"

            // Prefs & settings
            const val AUTO_ANSWER_PREFS = "auto_answer_enabled"
            const val MAIN_SETTINGS = "settings"
            const val DND_SETTINGS = "do_not_disturb_settings"
            const val SIP_SETTINGS = "sip_settings"

            const val SUPERVISIONS_SETTINGS = "supervisions_settings"
            const val SUPERVISIONS_URL = "supervisions_url"
            const val SUPERVISIONS_USER = "supervisions_user"
            const val SUPERVISIONS_PASSWORD = "supervisions_password"

            // Call States and actions (e.g. handling events from Calls)
            const val CALL_STATE_KEY = "call_state"
            const val CALL_STATE_INCOMING = "incoming"
            const val CALL_STATE_RINGING = "ringing"
            const val CALL_STATE_ONGOING = "ongoing"
            const val CALL_STATE_DIALING = "dialing"
            const val CALL_STATE_RELEASED = "released"
            const val CALL_STATE_CONNECTED = "connected"
            const val CALL_STATE_ENDED = "ended"
            const val CALL_STATE_DECLINED = "declined"
            const val CALL_STATE_OUTGOING = "outgoing"
            const val CALL_STATE_CANCELLED = "cancelled"
            const val CALL_STATE_MISSED = "missed"
            const val CALL_STATE_ERROR = "error"
            const val CALL_STATE_UPDATED_BY_REMOTE = "updated_by_remote"
            const val CALL_STATE_STREAMS_RUNNING = "streams_running"
            const val CALL_STATE_EARLY_MEDIA = "incoming_early_media"
            const val CALL_STATE_ACTION = "era.CALL_STATE"
            const val CALL_END_REASON_KEY = "call_end_reason"
            const val SIP_REGISTRATION_STATE_ACTION = "era.SIP_REGISTRATION_STATE"

            const val DEFAULT_LANGUAGE = "en"
            const val SELECTED_LANGUAGE = "selected_lang"
            const val APP_DEFAULT_BACKDOOR = "45660401"
            const val REGEX_PATTERN = "^(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$"



            // Registration refresh
            const val REGISTRATION_REFRESH_INTERVAL_MS = 3 * 60 * 1000L  // 3 minutes
            const val REGISTRATION_RETRY_DELAY_MS = 30_000L                // 30s after failure
            const val REGISTRATION_MAX_RETRIES = 3                          // max retry consecutives
            const val SIP_REGISTRATION_EXPIRES = 3600                       // expiry in seconds (1h)

            const val DARK_MODE_ENABLED = "dark_mode_enabled"
            const val MISSED_CALLS_LAST_SEEN = "missed_calls_last_seen"

            // Notification
            const val NOTIFICATION_CHANNEL_SERVICE = "era_call_service"
            const val NOTIFICATION_CHANNEL_INCOMING_CALL = "era_incoming_calls"
            const val NOTIFICATION_ID_FOREGROUND_SERVICE = 1
            const val NOTIFICATION_ID_INCOMING_CALL = 2
            const val ACTION_ANSWER_CALL = "era.ACTION_ANSWER_CALL"
            const val ACTION_DECLINE_CALL = "era.ACTION_DECLINE_CALL"
            const val EXTRA_INCOMING_CALL = "incoming_call"
            const val EXTRA_AUTO_ANSWER = "auto_answer_from_notification"
    }
}