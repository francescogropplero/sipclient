package era.data.dao

import era.data.model.TechnicianSettings
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

/**
 * Data Access Object for TechnicianSettings.
 * Manages CRUD for technician PINs and access.
 */
@Dao
interface TechnicianDao {
    /**
     * Inserts or replaces technician settings.
     * @param settings TechnicianSettings to insert
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(settings: TechnicianSettings)

    /**
     * Updates last access timestamp.
     * @param lastAccess Long new timestamp
     */
    @Update
    suspend fun updateLastAccess(settings: TechnicianSettings)

    /**
     * Gets current technician settings.
     * @return TechnicianSettings? or null if not exists
     */
    @Query("SELECT * FROM technician_settings WHERE id = 1")
    suspend fun getSettings(): TechnicianSettings?

    /**
     * Checks if first time setup.
     * @return Boolean true if first time
     */
    @Query("SELECT isFirstTime FROM technician_settings WHERE id = 1")
    suspend fun isFirstTime(): Boolean
}