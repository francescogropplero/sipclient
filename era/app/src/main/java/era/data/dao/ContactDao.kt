package era.data.dao

import era.data.model.Contact
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

/**
 * Data Access Object for Contact entity.
 * Provides methods to interact with the contacts table in the database.
 */
@Dao
interface ContactDao {
    /**
     * Inserts a new contact into the database.
     *
     * @param contact Contact the contact entity to insert
     * @return Long the inserted row ID
     */
    @Insert
    suspend fun insert(contact: Contact): Long

    /**
     * Updates an existing contact in the database.
     *
     * @param contact Contact the contact entity to update
     */
    @Update
    suspend fun update(contact: Contact)

    /**
     * Deletes a contact from the database.
     *
     * @param contact Contact the contact entity to delete
     */
    @Delete
    suspend fun delete(contact: Contact)

    /**
     * Retrieves all contacts for a specific mode (SIP or P2P).
     *
     * @param mode String the connection mode ("SIP" or "P2P")
     * @return List<Contact> list of contacts for the specified mode
     */
    @Query("SELECT * FROM contacts WHERE mode = :mode ORDER BY alias ASC")
    suspend fun getContactsByMode(mode: String): List<Contact>

    /**
     * Retrieves all contacts from the database.
     *
     * @return List<Contact> list of all contacts
     */
    @Query("SELECT * FROM contacts ORDER BY alias ASC")
    suspend fun getAllContacts(): List<Contact>

    /**
     * Deletes all contacts for a specific mode.
     *
     * @param mode String the connection mode ("SIP" or "P2P")
     */
    @Query("DELETE FROM contacts WHERE mode = :mode")
    suspend fun deleteContactsByMode(mode: String)
}