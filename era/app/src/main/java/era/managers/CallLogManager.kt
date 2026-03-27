package era.managers

import android.content.Context
import era.data.model.CallLog
import era.data.AppDatabase

class CallLogManager(context: Context) {
    private val callLogDao = AppDatabase.getDatabase(context).callLogDao()

    /**
     * Inserts a new call log entry.
     * @param callLog The CallLog entity to insert.
     * @return The inserted row ID.
     */
    suspend fun insert(callLog: CallLog): Long = callLogDao.insert(callLog)

    /**
     * Updates an existing call log entry.
     * @param callLog The CallLog entity to update.
     */
    suspend fun update(callLog: CallLog) = callLogDao.update(callLog)

    /**
     * Retrieves all call logs sorted by start time descending.
     * @return List of CallLog entities.
     */
    suspend fun getAll(): List<CallLog> = callLogDao.getAll()

    suspend fun countMissedSince(since: Long): Int = callLogDao.countMissedSince(since)
}