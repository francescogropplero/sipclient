package era.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entity class representing a contact entry in the database.
 * Supports both SIP and P2P modes with different field requirements.
 *
 * @property id Long unique identifier (auto-generated)
 * @property endpoint String? the endpoint (mandatory for SIP, null for P2P)
 * @property alias String the alias/identifier (mandatory for P2P, optional for SIP)
 * @property type String the type ("SIP" or "Video", default "SIP")
 * @property ip String? the IP address (mandatory for P2P, null for SIP)
 * @property port String? the port (mandatory for P2P, default "5060", null for SIP)
 * @property videoStream String? the video stream URL (optional)
 * @property mode String the connection mode ("SIP" or "P2P")
 * @property brand String? the brand of the intercom (e.g., "Akuvox", "2N", "IpDoor", ..., null for SIP type)
 * @property apiUrl String? the API URL for door control (required for Video type)
 * @property apiUsername String? the API username for door control (required for Video type)
 * @property apiPassword String? the API password for door control (required for Video type)
 * @property apiCode String? the API Code for door control (required for IpDoor only)
 * @property switchNumber Int, the switch to be activated in Door Control
 */
@Entity(tableName = "contacts")
data class Contact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val endpoint: String? = null,
    val alias: String = "",
    val type: String = "SIP", //  "SIP" or "Video"
    val ip: String? = null,
    val port: String? = null,
    val videoStream: String? = null,
    val mode: String = "SIP", // "SIP" or "P2P"
    val brand: String? = null,
    val apiUrl: String? = null,

    // Control switch fields
    val apiUsername: String? = null,
    val apiPassword: String? = null,
    val apiCode: String? = null,
    val switchNumber: Int = 1, // Default switch 1
)