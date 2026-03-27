package era.managers

/**
 * Interface for listening to technician mode state changes.
 *
 * Responsibilities:
 * - Defines callback for mode activation/deactivation events
 * - Can be implemented by any component (Activity, Fragment, Service)
 */
interface OnTechnicianModeStateChangeListener {
    /**
     * Called when technician mode state changes.
     *
     * Responsibilities:
     * - Notifies listener of new state
     * - Called on main thread (safe for UI updates)
     *
     * @param isActive Boolean true if mode is now active, false if deactivated
     */
    fun onTechnicianModeStateChanged(isActive: Boolean)
}