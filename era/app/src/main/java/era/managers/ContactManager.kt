package era.managers

import android.content.Context
import era.data.model.Contact
import era.data.AppDatabase

/**
 * Manager class for handling Contact database operations.
 * Provides methods to insert, update, delete and retrieve contacts.
 *
 * @property context Context the application context
 */
class ContactManager(context: Context) {
    private val contactDao = AppDatabase.getDatabase(context).contactDao()

    /**
     * Inserts a new contact into the database.
     *
     * @param contact Contact the contact to insert
     * @return Long the inserted row ID
     */
    suspend fun insert(contact: Contact): Long = contactDao.insert(contact)

    /**
     * Updates an existing contact in the database.
     *
     * @param contact Contact the contact to update
     */
    suspend fun update(contact: Contact) = contactDao.update(contact)

    /**
     * Deletes a contact from the database.
     *
     * @param contact Contact the contact to delete
     */
    suspend fun delete(contact: Contact) = contactDao.delete(contact)

    /**
     * Retrieves all contacts for a specific mode.
     *
     * @param mode String the connection mode ("SIP" or "P2P")
     * @return List<Contact> list of contacts for the specified mode
     */
    suspend fun getContactsByMode(mode: String): List<Contact> =
        contactDao.getContactsByMode(mode)

    /**
     * Retrieves all contacts from the database.
     *
     * @return List<Contact> list of all contacts
     */
    suspend fun getAllContacts(): List<Contact> = contactDao.getAllContacts()

    /**
     * Deletes all contacts for a specific mode.
     *
     * @param mode String the connection mode ("SIP" or "P2P")
     */
    suspend fun deleteContactsByMode(mode: String) =
        contactDao.deleteContactsByMode(mode)
}