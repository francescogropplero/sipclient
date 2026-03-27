package era.managers

import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.util.Log
import era.data.dao.TechnicianDao
import era.data.model.TechnicianSettings
import era.data.AppDatabase
import era.utils.AppConstants
import era.utils.EncryptionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.edit
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexboxLayout
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent

/**
 * Manager for Technician Mode operations.
 * Handles PIN management, validation, timeout checks, and mode activation.
 *
 * Responsibilities:
 * - Manages first-time setup and login workflows
 * - Validates normal and backdoor PINs
 * - Handles mode activation/deactivation with SharedPrefs and DB sync
 * - Monitors and enforces 15-minute timeout
 * - Provides encrypted PIN change functionality
 */
class TechnicianManager(private val context: Context) {
    private val technicianDao: TechnicianDao = AppDatabase.getDatabase(context).technicianDao()
    private val stateChangeListeners = mutableListOf<OnTechnicianModeStateChangeListener>()
    companion object {
        private const val TIMEOUT_MILLIS = 30 * 60 * 1000L // 30 minutes
        private const val PIN_LENGTH = 8
    }

    /**
     * Checks if first time setup is needed.
     *
     * Responsibilities:
     * - Queries DB for settings
     * - Returns true if no row exists (first run) or if `isFirstTime = true`
     * - Ensures correct first-time detection even on empty DB
     *
     * @return Boolean true if first time setup is needed
     */
    suspend fun isFirstTimeSetup(): Boolean = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings()
        if (settings == null) {
            val prefs = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, MODE_PRIVATE)
            prefs.edit {
                putBoolean(AppConstants.CONTACT_SECTION_ACTIVE, false)
            }

            true // No row = first time
        } else {
            settings.isFirstTime
        }
    }

    fun isContactSectionEnabled(): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, MODE_PRIVATE)

        val isSectionEnabled = prefs.getBoolean(AppConstants.CONTACT_SECTION_ACTIVE, false)

        return isSectionEnabled
    }

    /**
     * Sets up first time: encrypt and save PINs, set firstTime=false.
     * @param encryptedBackdoor String encrypted backdoor
     * @param encryptedNormal String encrypted normal
     */
    suspend fun setupFirstTime(encryptedBackdoor: String, encryptedNormal: String) = withContext(Dispatchers.IO) {
        val settings = TechnicianSettings(
            id = 1,
            backdoorPin = encryptedBackdoor,
            normalPin = encryptedNormal,
            lastAccess = System.currentTimeMillis(),
            isFirstTime = false
        )
        technicianDao.insertOrUpdate(settings)
    }

    /**
     * Validates normal PIN by decrypting and comparing.
     *
     * Responsibilities:
     * - Retrieves settings from DB
     * - Returns false if null or stored PIN is empty (invalid setup)
     * - Decrypts stored and input encrypted PINs, then compares plaintexts
     * - Logs for debug (masked – logs only lengths and match result, not actual PINs)
     * - Ensures security: silent fail if decrypt errors
     *
     * @param inputEncryptedNormal String input to compare (encrypted)
     * @return Boolean true if matches stored normal PIN
     */
    suspend fun validateNormalPin(inputEncryptedNormal: String): Boolean = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings() ?: run {
            Log.w("TechnicianManager", "No settings found - invalid login")
            return@withContext false
        }

        if (settings.normalPin.isNullOrEmpty()) {
            Log.w("TechnicianManager", "Stored normal PIN is empty - invalid setup")
            return@withContext false
        }

        Log.d("TechnicianManager", "Validating PIN: stored encrypted length=${settings.normalPin.length}, input encrypted length=${inputEncryptedNormal.length}")

        val decryptedStored = EncryptionUtils.decrypt(settings.normalPin)
        val decryptedInput = EncryptionUtils.decrypt(inputEncryptedNormal)

        // Check if decryption succeeded (non-empty results)
        if (decryptedStored.isEmpty() || decryptedInput.isEmpty()) {
            Log.e("TechnicianManager", "Decryption failed: stored empty=${decryptedStored.isEmpty()}, input empty=${decryptedInput.isEmpty()}")
            return@withContext false
        }

        val match = decryptedStored == decryptedInput

        Log.d(
            "TechnicianManager",
            "PIN validation: stored plaintext length=${decryptedStored.length}, " +
                    "input plaintext length=${decryptedInput.length}, match=$match"
        )

        if (!match) {
            Log.w("TechnicianManager", "PIN mismatch - login failed")
        }

        match
    }

    /**
     * Validates backdoor PIN by decrypting and comparing.
     *
     * Responsibilities:
     * - Retrieves settings from DB
     * - Returns false if null or stored backdoor PIN is empty
     * - Decrypts stored and input encrypted PINs, then compares plaintexts
     * - Logs for debug (masked)
     * - Ensures security: silent fail if decrypt errors
     *
     * @param inputEncryptedBackdoor String input to compare (encrypted)
     * @return Boolean true if matches stored backdoor PIN
     */
    suspend fun validateBackdoorPin(inputEncryptedBackdoor: String): Boolean = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings() ?: run {
            Log.w("TechnicianManager", "No settings found - backdoor validation failed")
            return@withContext false
        }

        if (settings.backdoorPin.isNullOrEmpty()) {
            Log.w("TechnicianManager", "Stored backdoor PIN is empty - invalid setup")
            return@withContext false
        }

        val decryptedStored = EncryptionUtils.decrypt(settings.backdoorPin)
        val decryptedInput = EncryptionUtils.decrypt(inputEncryptedBackdoor)
        val match = decryptedStored == decryptedInput

        Log.d(
            "TechnicianManager",
            "Backdoor validation: stored length=${decryptedStored.length}, " +
                    "input length=${decryptedInput.length}, match=$match"
        )

        if (!match) {
            Log.w("TechnicianManager", "Backdoor PIN mismatch")
        }

        match
    }

    /**
     * Updates last access timestamp.
     */
    suspend fun updateLastAccess() = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings() ?: return@withContext
        val updated = settings.copy(lastAccess = System.currentTimeMillis())
        technicianDao.insertOrUpdate(updated)
    }

    /**
     * Updates last access to 0 (logout).
     * @param timestamp Long new timestamp (0 for logout)
     */
    suspend fun updateLastAccess(timestamp: Long) = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings() ?: return@withContext
        val updated = settings.copy(lastAccess = timestamp)
        technicianDao.insertOrUpdate(updated)
    }

    /**
     * Updates normal PIN.
     * @param encryptedNewPin String new encrypted PIN
     */
    suspend fun updateNormalPin(encryptedNewPin: String) = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings() ?: return@withContext
        val updated = settings.copy(normalPin = encryptedNewPin)
        technicianDao.insertOrUpdate(updated)
    }

    /**
     * Gets last access timestamp.
     * @return Long timestamp
     */
    suspend fun getLastAccess(): Long = withContext(Dispatchers.IO) {
        val settings = technicianDao.getSettings() ?: return@withContext 0L
        settings.lastAccess
    }

    /**
     * Validates PIN format (8 digits only).
     *
     * Responsibilities:
     * - Checks PIN length is exactly 8
     * - Ensures PIN contains only digits (0-9)
     *
     * @param pin String the PIN to validate
     * @return Boolean true if valid (exactly 8 digits)
     */
    fun validatePinFormat(pin: String): Boolean {
        return pin.length == PIN_LENGTH && pin.matches(Regex("\\d{$PIN_LENGTH}"))
    }

    /**
     * Checks if technician mode is currently active.
     *
     * Responsibilities:
     * - Reads SharedPreferences flag for immediate state
     * - Does NOT check timeout (use checkAndHandleTimeout for expiration)
     *
     * @return Boolean true if mode is active
     */
    fun isActive(): Boolean {
        val sharedPref = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        return sharedPref.getBoolean(AppConstants.TECHNICIAN_ACTIVE_MODE, false)
    }

    /**
     * Activates technician mode.
     *
     * Responsibilities:
     * - Sets SharedPreferences flag to true
     * - Updates DB timestamp to current time
     * - Logs activation
     * - Notifies listeners of the state change
     *
     * @return Unit (side effects: updates SharedPrefs and DB)
     */
    suspend fun activate() = withContext(Dispatchers.IO) {
        val sharedPref = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        sharedPref.edit().putBoolean(AppConstants.TECHNICIAN_ACTIVE_MODE, true).apply()
        updateLastAccess()
        Log.d("TechnicianManager", "Technician mode activated")

        // Notify listeners on main thread
        withContext(Dispatchers.Main) {
            notifyStateChange(true)
        }
    }

    /**
     * Deactivates technician mode.
     *
     * Responsibilities:
     * - Sets SharedPreferences flag to false
     * - Resets DB timestamp to 0 (logout)
     * - Logs deactivation
     * - Notifies listeners of the state change
     *
     * @return Unit (side effects: updates SharedPrefs and DB)
     */
    suspend fun deactivate() = withContext(Dispatchers.IO) {
        val sharedPref = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        sharedPref.edit().putBoolean(AppConstants.TECHNICIAN_ACTIVE_MODE, false).apply()
        updateLastAccess(0L)
        Log.d("TechnicianManager", "Technician mode deactivated")

        // Notify listeners on main thread
        withContext(Dispatchers.Main) {
            notifyStateChange(false)
        }
    }

    /**
     * Handles first-time setup with validation.
     *
     * Responsibilities:
     * - Validates backdoor PIN format
     * - Validates normal PIN format
     * - Encrypts both PINs
     * - Saves to DB via setupFirstTime()
     * - Activates mode automatically
     *
     * @param backdoorPin String plaintext backdoor PIN (8 digits)
     * @param normalPin String plaintext normal PIN (8 digits)
     * @return Result<Unit> Success if setup complete, Failure with error message
     */
    suspend fun handleFirstTimeSetup(
        backdoorPin: String,
        normalPin: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Validate formats
            if (!validatePinFormat(backdoorPin)) {
                return@withContext Result.failure(Exception("Invalid backdoor PIN format"))
            }
            if (!validatePinFormat(normalPin)) {
                return@withContext Result.failure(Exception("Invalid normal PIN format"))
            }

            // Encrypt PINs
            val encryptedBackdoor = EncryptionUtils.encrypt(backdoorPin)
            val encryptedNormal = EncryptionUtils.encrypt(normalPin)

            if (encryptedBackdoor.isEmpty() || encryptedNormal.isEmpty()) {
                return@withContext Result.failure(Exception("Encryption failed"))
            }

            // Save to DB
            setupFirstTime(encryptedBackdoor, encryptedNormal)

            // Activate mode
            activate()

            Log.d("TechnicianManager", "First-time setup completed successfully")
            Result.success(Unit)

        } catch (e: Exception) {
            Log.e("TechnicianManager", "Error during first-time setup", e)
            Result.failure(e)
        }
    }

    /**
     * Handles login attempt with normal or backdoor PIN.
     *
     * Responsibilities:
     * - Validates PIN format
     * - Encrypts PIN
     * - Validates against DB (normal or backdoor based on flag)
     * - On success: activates mode
     * - On failure: returns error result
     *
     * @param pin String plaintext PIN (8 digits)
     * @param isBackdoor Boolean true if using backdoor recovery
     * @return Result<Unit> Success if login valid and mode activated, Failure with error message
     */
    suspend fun handleLogin(
        pin: String,
        isBackdoor: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Validate format
            if (!validatePinFormat(pin)) {
                return@withContext Result.failure(Exception("Invalid PIN format"))
            }

            // Encrypt PIN
            val encryptedPin = EncryptionUtils.encrypt(pin)
            if (encryptedPin.isEmpty()) {
                return@withContext Result.failure(Exception("Encryption failed"))
            }

            // Validate against DB
            val isValid = if (isBackdoor) {
                validateBackdoorPin(encryptedPin)
            } else {
                validateNormalPin(encryptedPin)
            }

            // If was invalid, and we're not explicitly using backdoor,
            // we'll try backdoor as well
            if (!isValid && !isBackdoor) {
                val backdoorPinOk = validateBackdoorPin(encryptedPin)
                if (!backdoorPinOk) {
                    return@withContext Result.failure(Exception("Invalid PIN"))
                }
            } else if (!isValid) {
                return@withContext Result.failure(Exception("Invalid PIN"))
            }


            // Activate mode
            activate()

            Log.d("TechnicianManager", "Login successful with ${if (isBackdoor) "backdoor" else "normal"} PIN")
            Result.success(Unit)

        } catch (e: Exception) {
            Log.e("TechnicianManager", "Error during login", e)
            Result.failure(e)
        }
    }

    /**
     * Handles PIN change with validation.
     *
     * Responsibilities:
     * - Validates new PIN format
     * - Validates confirm PIN matches new PIN
     * - Encrypts new PIN
     * - Updates DB via updateNormalPin()
     *
     * @param newPin String plaintext new PIN (8 digits)
     * @param confirmPin String plaintext confirm PIN (must match newPin)
     * @return Result<Unit> Success if PIN changed, Failure with error message
     */
    suspend fun handlePinChange(
        newPin: String,
        confirmPin: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Validate format
            if (!validatePinFormat(newPin)) {
                return@withContext Result.failure(Exception("Invalid new PIN format"))
            }

            // Check match
            if (newPin != confirmPin) {
                return@withContext Result.failure(Exception("PINs do not match"))
            }

            // Encrypt new PIN
            val encryptedNewPin = EncryptionUtils.encrypt(newPin)
            if (encryptedNewPin.isEmpty()) {
                return@withContext Result.failure(Exception("Encryption failed"))
            }

            // Update DB
            updateNormalPin(encryptedNewPin)

            Log.d("TechnicianManager", "PIN changed successfully")
            Result.success(Unit)

        } catch (e: Exception) {
            Log.e("TechnicianManager", "Error during PIN change", e)
            Result.failure(e)
        }
    }

    /**
     * Checks if mode is expired (15 minutes timeout) and deactivates if needed.
     *
     * Responsibilities:
     * - Checks if mode is currently active (SharedPrefs flag)
     * - If active: retrieves last access timestamp from DB
     * - Compares with current time (15-minute threshold)
     * - If expired: deactivates mode automatically
     *
     * @return Boolean true if timeout occurred and mode was deactivated
     */
    suspend fun checkAndHandleTimeout(): Boolean = withContext(Dispatchers.IO) {
        if (!isActive()) {
            return@withContext false // Not active, no timeout
        }

        val lastAccess = getLastAccess()
        val timeoutThreshold = System.currentTimeMillis() - TIMEOUT_MILLIS

        if (lastAccess < timeoutThreshold) {
            // Timeout occurred
            deactivate()
            Log.d("TechnicianManager", "Technician mode expired after 15 minutes of inactivity")
            return@withContext true
        }

        false // Still within timeout window
    }

    /**
     * Determines the current UI state for technician mode dialog.
     *
     * Responsibilities:
     * - Checks first-time setup status
     * - Checks active mode status
     * - Returns appropriate state enum
     *
     * @return TechnicianModeState the current state (FIRST_TIME, LOGIN, or ACTIVE)
     */
    suspend fun getCurrentState(): TechnicianModeState = withContext(Dispatchers.IO) {
        when {
            isFirstTimeSetup() -> TechnicianModeState.FIRST_TIME
            !isActive() -> TechnicianModeState.LOGIN
            else -> TechnicianModeState.ACTIVE
        }
    }

    /**
     * Registers a listener for state changes.
     *
     * Responsibilities:
     * - Adds listener to internal list
     * - Prevents duplicate registrations
     *
     * @param listener OnTechnicianModeStateChangeListener to register
     */
    fun addStateChangeListener(listener: OnTechnicianModeStateChangeListener) {
        if (!stateChangeListeners.contains(listener)) {
            stateChangeListeners.add(listener)
            Log.d("TechnicianManager", "State change listener added")
        }
    }

    /**
     * Unregisters a listener for state changes.
     *
     * Responsibilities:
     * - Removes listener from internal list
     * - Safe to call even if listener not registered
     *
     * @param listener OnTechnicianModeStateChangeListener to unregister
     */
    fun removeStateChangeListener(listener: OnTechnicianModeStateChangeListener) {
        stateChangeListeners.remove(listener)
        Log.d("TechnicianManager", "State change listener removed")
    }

    /**
     * Notifies all registered listeners of state change.
     *
     * Responsibilities:
     * - Iterates through all listeners
     * - Calls onTechnicianModeStateChanged on each
     * - Safe even if listeners list is empty
     *
     * @param isActive Boolean new state (true = active, false = inactive)
     */
    private fun notifyStateChange(isActive: Boolean) {
        stateChangeListeners.forEach { listener ->
            listener.onTechnicianModeStateChanged(isActive)
        }
        Log.d("TechnicianManager", "Notified ${stateChangeListeners.size} listeners: isActive=$isActive")
    }

    /**
     * Enum representing technician mode UI states.
     */
    enum class TechnicianModeState {
        FIRST_TIME,  // Needs setup (backdoor + normal PIN)
        LOGIN,       // Needs login (normal PIN or backdoor recovery)
        ACTIVE       // Mode is active (show controls)
    }
}