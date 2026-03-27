package era.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entity for technician mode settings.
 * Stores encrypted PINs and access timestamp.
 *
 * @property id Int primary key (singleton=1)
 * @property backdoorPin String? encrypted backdoor PIN
 * @property normalPin String encrypted normal PIN
 * @property lastAccess Long timestamp of last access
 * @property isFirstTime Boolean true if first setup needed
 */
@Entity(tableName = "technician_settings")
data class TechnicianSettings(
    @PrimaryKey val id: Int = 1,
    val backdoorPin: String? = null,
    val normalPin: String? = null,
    val lastAccess: Long = 0L,
    val isFirstTime: Boolean = true
)