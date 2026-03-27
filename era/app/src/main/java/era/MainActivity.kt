package era

import era.databinding.ActivityMainBinding
import com.github.angads25.toggle.widget.LabeledSwitch
import com.github.angads25.toggle.interfaces.OnToggledListener
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.LayoutRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.navigation.findNavController
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.navigateUp
import androidx.lifecycle.lifecycleScope
import com.github.angads25.toggle.model.ToggleableView
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import era.managers.DoNotDisturbManager
import era.managers.TechnicianManager
import era.ui.settings.TechnicianModeDialogFragment
import era.ui.call.IncomingCallDialog
import era.ui.settings.SettingsFragment
import era.utils.AppConstants
import era.managers.BrightnessManager
import era.managers.ThemeManager
import era.utils.ConnectivityHelper
import era.utils.ToolbarMenuHelper
import era.utils.ToastUtils
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity(), TechnicianModeDialogFragment.OnTechnicianModeChangedListener {

    private val AUDIO_PERMISSIONS = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.MODIFY_AUDIO_SETTINGS,
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.POST_NOTIFICATIONS
        )
    } else {
        arrayOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.MODIFY_AUDIO_SETTINGS,
            android.Manifest.permission.CAMERA
        )
    }
    private val AUDIO_PERMISSION_REQUEST_CODE = 1001

    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var binding: ActivityMainBinding
    private val fusedLocationClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }
    private lateinit var app: EraApp
    private lateinit var doNotDisturbManager: DoNotDisturbManager
    private lateinit var sipStateReceiver: BroadcastReceiver

    private lateinit var dndPrefsListener: SharedPreferences.OnSharedPreferenceChangeListener
    private lateinit var sipPrefsListener: SharedPreferences.OnSharedPreferenceChangeListener
    private lateinit var connectivityListener: SharedPreferences.OnSharedPreferenceChangeListener

    val technicianManager: TechnicianManager by lazy { TechnicianManager(this) }

    private val menuDebounceHandler = Handler(Looper.getMainLooper())
    private var pendingMenuInvalidate: Runnable? = null

    /** Debounced invalidateOptionsMenu — collapses rapid-fire calls into one. */
    private fun debouncedInvalidateOptionsMenu() {
        pendingMenuInvalidate?.let { menuDebounceHandler.removeCallbacks(it) }
        pendingMenuInvalidate = Runnable { invalidateOptionsMenu() }
        menuDebounceHandler.postDelayed(pendingMenuInvalidate!!, 200)
    }

    private val timeoutHandler = Handler(Looper.getMainLooper())
    private val timeoutRunnable = object : Runnable {
        override fun run() {
            lifecycleScope.launch {
                try {
                    checkTechnicianTimeout()
                } catch (e: Exception) {
                    Log.e("TechnicianPolling", "Error during timeout check", e)
                }
            }
            timeoutHandler.postDelayed(this, 60_000L)
        }
    }

    private val callStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.getStringExtra(AppConstants.CALL_STATE_KEY)?.let { state ->
                when (state) {
                    AppConstants.CALL_STATE_INCOMING -> {
                        if (!app.isInBackground) {
                            IncomingCallDialog().show(supportFragmentManager, "incoming_call_dialog")
                        }
                    }
                    AppConstants.CALL_STATE_OUTGOING -> {
                        val dialog = IncomingCallDialog()
                        val args = Bundle().apply { putBoolean("isOutgoing", true) }
                        dialog.arguments = args
                        dialog.show(supportFragmentManager, "outgoing_call_dialog")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as EraApp
        initManagersAndClients()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (!hasAudioPermissions()) {
            requestPermissions(AUDIO_PERMISSIONS, AUDIO_PERMISSION_REQUEST_CODE)
        }

        connectivityListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AppConstants.SIP_REGISTRATION_STATE_ACTION) {
                debouncedInvalidateOptionsMenu()
            }
        }
        val sipPrefs = getSharedPreferences(AppConstants.SIP_SETTINGS, MODE_PRIVATE)
        sipPrefs.registerOnSharedPreferenceChangeListener(connectivityListener)

        // Force deactivation only on cold starts, not on config changes (e.g., rotation)
        if (savedInstanceState == null) {
            lifecycleScope.launch {
                try {
                    if (technicianManager.isActive()) {
                        technicianManager.deactivate()
                        invalidateOptionsMenu()
                        Log.d("MainActivity", "Forced deactivation on cold start")
                    }
                } catch (e: Exception) {
                    Log.e("MainActivity", "Error during cold start deactivation", e)
                }
            }
        }

        // Smooth dark mode transition crossfade
        ThemeManager.applyTransitionOverlay(window.decorView as ViewGroup, this)

        setSupportActionBar(binding.toolbar)
        val navController = findNavController(R.id.nav_host_fragment_content_main)
        appBarConfiguration = AppBarConfiguration(setOf(R.id.nav_intercom), null)
        setupActionBarWithNavController(navController, appBarConfiguration)

        setupBroadcastReceivers()
        setupPreferencesListeners()
        setupNavigationTitles(navController)

        timeoutHandler.post(timeoutRunnable)

        handleIncomingCallIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingCallIntent(intent)
    }

    private fun handleIncomingCallIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AppConstants.EXTRA_INCOMING_CALL, false) == true) {
            val autoAnswer = intent.getBooleanExtra(AppConstants.EXTRA_AUTO_ANSWER, false)
            intent.removeExtra(AppConstants.EXTRA_INCOMING_CALL)
            intent.removeExtra(AppConstants.EXTRA_AUTO_ANSWER)

            app.cancelIncomingCallNotification()

            val call = app.core.currentCall
            if (call != null && !app.isCoreStopped) {
                if (autoAnswer && (call.state == org.linphone.core.Call.State.IncomingReceived
                            || call.state == org.linphone.core.Call.State.IncomingEarlyMedia)) {
                    try {
                        val params = app.core.createCallParams(call)
                        params?.isVideoEnabled = true
                        params?.videoDirection = org.linphone.core.MediaDirection.SendRecv
                        call.acceptWithParams(params)
                        Log.d("MainActivity", "Auto-answered call from notification")
                    } catch (e: Exception) {
                        Log.e("MainActivity", "Failed to auto-answer call", e)
                    }
                }

                val isOutgoing = call.dir == org.linphone.core.Call.Dir.Outgoing
                val dialog = IncomingCallDialog()
                if (isOutgoing) {
                    dialog.arguments = Bundle().apply { putBoolean("isOutgoing", true) }
                }
                dialog.show(supportFragmentManager, "incoming_call_dialog")
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val context = SettingsFragment.applyLocale(newBase)
        super.attachBaseContext(context)
    }

    // ── Navigation ──

    private fun setupNavigationTitles(navController: androidx.navigation.NavController) {
        navController.addOnDestinationChangedListener { controller, destination, _ ->
            val title = when (destination.id) {
                R.id.nav_intercom -> getString(R.string.intercom_menu)
                R.id.nav_settings -> getString(R.string.settings_menu)
                R.id.nav_supervisions -> getString(R.string.supervisions)
                R.id.nav_brightness -> getString(R.string.brightness_menu)
                R.id.nav_sip -> getString(R.string.sip_menu)
                R.id.nav_call_log -> getString(R.string.call_log_header)
                R.id.nav_contacts -> getString(R.string.contacts)
                R.id.nav_supervisions_settings -> getString(R.string.supervisions_settings_title)
                else -> getString(R.string.app_name)
            }
            supportActionBar?.title = title

            if (destination.id != R.id.nav_intercom) {
                supportActionBar?.setDisplayHomeAsUpEnabled(true)
                val previousDestId = controller.previousBackStackEntry?.destination?.id
                if (previousDestId == R.id.nav_intercom || previousDestId == null) {
                    ContextCompat.getDrawable(this, R.drawable.ic_home)?.let { homeIcon ->
                        homeIcon.setTint(ContextCompat.getColor(this, R.color.text_primary))
                        supportActionBar?.setHomeAsUpIndicator(homeIcon)
                    }
                } else {
                    ContextCompat.getDrawable(this, R.drawable.arrow_back_ios_new_24px)?.let { backIcon ->
                        backIcon.setTint(ContextCompat.getColor(this, R.color.text_primary))
                        supportActionBar?.setHomeAsUpIndicator(backIcon)
                    }
                }
            } else {
                supportActionBar?.setDisplayHomeAsUpEnabled(false)
            }
        }
    }

    // ── Toggle dialogs ──

    private fun showToggleDialog(
        @LayoutRes layoutRes: Int,
        switchId: Int,
        @StringRes titleRes: Int,
        initialStateProvider: () -> Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        val dialogView = LayoutInflater.from(this).inflate(layoutRes, null)
        val labeledSwitch = dialogView.findViewById<LabeledSwitch>(switchId)

        labeledSwitch.setOn(initialStateProvider())

        labeledSwitch.setOnToggledListener(object : OnToggledListener {
            override fun onSwitched(toggleableView: ToggleableView, isOn: Boolean) {
                onToggle(isOn)
                invalidateOptionsMenu()
            }
        })

        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setView(dialogView)
            .setPositiveButton(R.string.ok) { dialog, _ -> dialog.dismiss() }
            .setCancelable(true)
            .show()
    }

    fun showContactSettingsPopup() {
        showToggleDialog(
            layoutRes = R.layout.dialog_contact_settings,
            switchId = R.id.show_contact_switch,
            titleRes = R.string.show_call_log,
            initialStateProvider = { technicianManager.isContactSectionEnabled() }
        ) { isOn ->
            val prefs = getSharedPreferences(AppConstants.MAIN_SETTINGS, MODE_PRIVATE)
            prefs.edit {
                putBoolean(AppConstants.CONTACT_SECTION_ACTIVE, isOn)
            }
        }
    }

    private fun showDndPopup() {
        showToggleDialog(
            layoutRes = R.layout.dialog_dnd,
            switchId = R.id.dnd_switch,
            titleRes = R.string.do_not_disturb,
            initialStateProvider = { doNotDisturbManager.isDoNotDisturbEnabled() }
        ) { isOn ->
            if (isOn) doNotDisturbManager.enableDoNotDisturb()
            else doNotDisturbManager.disableDoNotDisturb()
        }
    }

    private fun showAutoAnswerPopup() {
        showToggleDialog(
            layoutRes = R.layout.dialog_auto_answer,
            switchId = R.id.auto_answer_switch,
            titleRes = R.string.auto_answer,
            initialStateProvider = { app.isAutoAnswerEnabled() }
        ) { isOn ->
            val sharedPref = getSharedPreferences(AppConstants.SIP_SETTINGS, MODE_PRIVATE)
            sharedPref.edit {
                putBoolean(AppConstants.AUTO_ANSWER_PREFS, isOn)
                apply()
            }
            app.reconfigureSip()
        }
    }

    // ── Technician mode (delegated to DialogFragment) ──

    fun showTechnicianModeDialogFromSettings() {
        showTechnicianModeDialog()
    }

    private fun showTechnicianModeDialog() {
        TechnicianModeDialogFragment.newInstance()
            .show(supportFragmentManager, "technician_mode_dialog")
    }

    fun showTechnicianModeDialogForPinChange() {
        TechnicianModeDialogFragment.newInstance(pinChangeOnly = true)
            .show(supportFragmentManager, "technician_pin_change_dialog")
    }

    override fun onTechnicianModeChanged() {
        invalidateOptionsMenu()
    }

    // ── Brightness (delegated to BrightnessManager) ──

    fun setScreenBrightness(brightness: Float) {
        BrightnessManager.setScreenBrightness(this, brightness)
    }

    // ── Toolbar menu ──

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.toolbar_icons, menu)
        ConnectivityHelper.updateConnectivityIcon(this, app, menu.findItem(R.id.action_connection))
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        super.onPrepareOptionsMenu(menu)
        return ToolbarMenuHelper.prepareOptionsMenu(
            this, menu, app, doNotDisturbManager,
            isTechnicianActive = technicianManager.isActive(),
            isDarkMode = ThemeManager.isDarkModeEnabled(this)
        )
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_dnd -> { showDndPopup(); true }
            R.id.action_auto_answer -> { showAutoAnswerPopup(); true }
            R.id.action_connection -> {
                ConnectivityHelper.performManualConnectivityRefresh(
                    this, app, ::invalidateOptionsMenu
                ) { block -> lifecycleScope.launch { block() } }
                true
            }
            R.id.action_technician -> { showTechnicianModeDialog(); true }
            R.id.action_supervision_settings -> {
                findNavController(R.id.nav_host_fragment_content_main).navigate(R.id.nav_supervisions_settings)
                true
            }
            R.id.action_dark_mode -> {
                ThemeManager.toggleDarkMode(this, window.decorView.rootView)
                true
            }
            R.id.action_options -> {
                val anchor = binding.toolbar.findViewById<View>(R.id.action_options)
                if (anchor != null) showOptionsPopupMenu(anchor)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showOptionsPopupMenu(anchor: View) {
        val primaryColor = ContextCompat.getColor(this, R.color.text_primary)
        val isTechnicianActive = technicianManager.isActive()

        val items = buildList {
            if (isTechnicianActive) {
                add(ToolbarMenuHelper.PopupItem(R.drawable.ic_handyman, primaryColor, getString(R.string.technician_mode)) { showTechnicianModeDialog() })
                add(ToolbarMenuHelper.PopupItem(R.drawable.settings_input_component_24px, primaryColor, getString(R.string.supervisions_settings_title)) {
                    findNavController(R.id.nav_host_fragment_content_main).navigate(R.id.nav_supervisions_settings)
                })
                add(ToolbarMenuHelper.PopupItem(
                    if (app.isAutoAnswerEnabled()) R.drawable.ic_campaign else R.drawable.ic_campaign_off,
                    primaryColor, getString(R.string.auto_answer_title)
                ) { showAutoAnswerPopup() })
            }
            add(ToolbarMenuHelper.PopupItem(
                if (doNotDisturbManager.isDoNotDisturbEnabled()) R.drawable.ic_notifications_off else R.drawable.ic_notifications,
                primaryColor, getString(R.string.do_not_disturb)
            ) { showDndPopup() })
            add(ToolbarMenuHelper.PopupItem(
                if (ThemeManager.isDarkModeEnabled(this@MainActivity)) R.drawable.ic_light_mode else R.drawable.ic_dark_mode,
                primaryColor, getString(R.string.dark_mode_title)
            ) { ThemeManager.toggleDarkMode(this@MainActivity, window.decorView.rootView) })
            add(ToolbarMenuHelper.PopupItem(
                R.drawable.ic_connection,
                ContextCompat.getColor(this@MainActivity, if (app.isSipConnected()) R.color.green else R.color.red),
                getString(R.string.connection_title)
            ) {
                ConnectivityHelper.performManualConnectivityRefresh(
                    this@MainActivity, app, ::invalidateOptionsMenu
                ) { block -> lifecycleScope.launch { block() } }
            })
        }

        ToolbarMenuHelper.showOptionsPopupMenu(this, anchor, items)
    }

    override fun onSupportNavigateUp(): Boolean {
        val navController = findNavController(R.id.nav_host_fragment_content_main)
        return navController.navigateUp(appBarConfiguration) || super.onSupportNavigateUp()
    }

    // ── Lifecycle ──

    override fun onPause() {
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        BrightnessManager.restoreBrightness(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        LocalBroadcastManager.getInstance(this).unregisterReceiver(callStateReceiver)
        LocalBroadcastManager.getInstance(this).unregisterReceiver(sipStateReceiver)
        timeoutHandler.removeCallbacks(timeoutRunnable)
        pendingMenuInvalidate?.let { menuDebounceHandler.removeCallbacks(it) }

        val dndPrefs = getSharedPreferences(AppConstants.DND_SETTINGS, MODE_PRIVATE)
        dndPrefs.unregisterOnSharedPreferenceChangeListener(dndPrefsListener)
        val sipPrefs = getSharedPreferences(AppConstants.SIP_SETTINGS, MODE_PRIVATE)
        sipPrefs.unregisterOnSharedPreferenceChangeListener(sipPrefsListener)
        sipPrefs.unregisterOnSharedPreferenceChangeListener(connectivityListener)

        if (!isChangingConfigurations && isFinishing
            && !app.isInBackground
            && app.core.currentCall == null) {
            app.unregisterAndStop()
        }
    }

    // ── Setup helpers ──

    private fun initManagersAndClients() {
        doNotDisturbManager = app.getDoNotDisturbManager()
    }

    private fun setupBroadcastReceivers() {
        LocalBroadcastManager.getInstance(this)
            .registerReceiver(callStateReceiver, IntentFilter(AppConstants.CALL_STATE_ACTION))

        sipStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                debouncedInvalidateOptionsMenu()
            }
        }
        LocalBroadcastManager.getInstance(this).registerReceiver(
            sipStateReceiver,
            IntentFilter(AppConstants.SIP_REGISTRATION_STATE_ACTION)
        )
    }

    private fun setupPreferencesListeners() {
        val dndPrefs = getSharedPreferences(AppConstants.DND_SETTINGS, MODE_PRIVATE)
        dndPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == DoNotDisturbManager.KEY_DO_NOT_DISTURB_ENABLED) {
                debouncedInvalidateOptionsMenu()
            }
        }
        dndPrefs.registerOnSharedPreferenceChangeListener(dndPrefsListener)

        val sipPrefs = getSharedPreferences(AppConstants.SIP_SETTINGS, MODE_PRIVATE)
        sipPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AppConstants.AUTO_ANSWER_PREFS) {
                debouncedInvalidateOptionsMenu()
            }
        }
        sipPrefs.registerOnSharedPreferenceChangeListener(sipPrefsListener)
    }

    // ── Technician timeout ──

    private suspend fun checkTechnicianTimeout() {
        val wasExpired = technicianManager.checkAndHandleTimeout()
        if (wasExpired) {
            invalidateOptionsMenu()
            ToastUtils.showError(this, getString(R.string.technician_mode_expired))
        }
    }

    // ── Permissions ──

    private fun hasAudioPermissions(): Boolean {
        return AUDIO_PERMISSIONS.all {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == AUDIO_PERMISSION_REQUEST_CODE) {
            if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                Log.d("MainActivity", "Audio permissions granted")
            } else {
                Log.w("MainActivity", "Audio permissions denied! App won't work correctly")
            }
        }
    }
}
