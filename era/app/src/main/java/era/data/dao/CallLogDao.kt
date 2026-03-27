package era.data.dao

import era.data.model.CallLog
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface CallLogDao {
    /**
     * Inserts a new call log entry.
     * @param callLog The CallLog entity to insert.
     * @return The inserted row ID.
     */
    @Insert
    suspend fun insert(callLog: CallLog): Long

    /**
     * Updates an existing call log entry.
     * @param callLog The CallLog entity to update.
     */
    @Update
    suspend fun update(callLog: CallLog)

    /**
     * Retrieves all call logs sorted by start time descending.
     * @return List of CallLog entities.
     */
    @Query("SELECT * FROM call_logs ORDER BY startTime DESC")
    suspend fun getAll(): List<CallLog>

    @Query("SELECT COUNT(*) FROM call_logs WHERE status = 'missed' AND startTime > :since")
    suspend fun countMissedSince(since: Long): Int
}
