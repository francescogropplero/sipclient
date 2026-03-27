package era.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import era.data.model.CallLog
import era.data.dao.CallLogDao
import era.data.model.Contact
import era.data.dao.ContactDao
import era.data.model.TechnicianSettings
import era.data.dao.TechnicianDao

@Database(
    entities = [CallLog::class, Contact::class, TechnicianSettings::class],
    exportSchema = false,
    version = 4
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun callLogDao(): CallLogDao
    abstract fun contactDao(): ContactDao
    abstract fun technicianDao(): TechnicianDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * Gets the singleton instance of the database.
         *
         * @param context Context the application context
         * @return AppDatabase the database instance
         */
        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "app_database"
                )
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}