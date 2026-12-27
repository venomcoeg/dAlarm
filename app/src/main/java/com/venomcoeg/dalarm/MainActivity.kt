package com.venomcoeg.dalarm

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.CountDownTimer
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.FirebaseApp
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.InfoRepository
import com.venomcoeg.dalarm.data.OnboardingStatus
import com.venomcoeg.dalarm.data.ReportRepository
import com.venomcoeg.dalarm.data.SecurityManager
import com.venomcoeg.dalarm.data.ThemeManager
import com.venomcoeg.dalarm.data.WargaCrosscheckRepository
import com.venomcoeg.dalarm.model.InfoItem
import com.venomcoeg.dalarm.model.ReportItem
import com.venomcoeg.dalarm.model.UserProfile
import com.venomcoeg.dalarm.model.WargaCrosscheck
import com.venomcoeg.dalarm.util.AppLockManager
import com.venomcoeg.dalarm.util.AppSessionTracker
import com.venomcoeg.dalarm.util.OneShotLocation
import com.venomcoeg.dalarm.util.PoweredByFooter
import com.venomcoeg.dalarm.util.SecurityGuard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

class MainActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository
    private lateinit var reportRepository: ReportRepository
    private lateinit var infoRepository: InfoRepository
    private lateinit var securityManager: SecurityManager
    private lateinit var appLockManager: AppLockManager
    private lateinit var securityGateViewModel: SecurityGateViewModel
    private lateinit var wargaCrosscheckRepository: WargaCrosscheckRepository
    private lateinit var securityLauncher: ActivityResultLauncher<Intent>
    private lateinit var profile: UserProfile
    private var wargaCrosscheckDialog: AlertDialog? = null
    private val dismissedCrosscheckIds = mutableSetOf<String>()
    private var crosscheckFirestoreSyncStarted = false
    private var unlockedThisInstance = false
    private var mainContentInitialized = false
    private var observedBackgroundGeneration = 0L
    private var onboardingRecheckInProgress = false
    private var permissionWarningShowing = false
    private var appLockPromptActive = false
    private var appLockPinDialog: AlertDialog? = null
    private var appLockStatusDialog: AlertDialog? = null
    private var pendingSecurityPurpose: String? = null
    private var pendingSecurityAction: (() -> Unit)? = null
    private var pendingSecurityCancelAction: (() -> Unit)? = null
    private lateinit var reportAdapter: ReportAdapter
    private lateinit var infoAdapter: InfoAdapter
    private val historyFilterButtons = mutableListOf<Pair<String, MaterialButton>>()
    private lateinit var historyStatus: TextView
    private lateinit var infoStatus: TextView
    private lateinit var infoReloadButton: MaterialButton
    private lateinit var historyPanel: View
    private lateinit var infoPanel: View
    private lateinit var homePanel: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        observedBackgroundGeneration = AppSessionTracker.currentBackgroundGeneration
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!mainContentInitialized) {
                    finish()
                    return
                }
                if (pendingSecurityPurpose != null || appLockPromptActive) return
                val nav = findViewById<BottomNavigationView>(R.id.bottomNavigation)
                if (nav.selectedItemId != R.id.navigation_home) {
                    nav.selectedItemId = R.id.navigation_home
                } else {
                    finishAffinity()
                }
            }
        })
        securityLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleSecurityResult(result.resultCode)
        }
        authRepository = AuthRepository(this)
        reportRepository = ReportRepository(this)
        infoRepository = InfoRepository(this)
        securityManager = SecurityManager(this)
        appLockManager = AppLockManager(this)
        wargaCrosscheckRepository = WargaCrosscheckRepository(this)
        securityGateViewModel = ViewModelProvider(this)[SecurityGateViewModel::class.java]
        profile = authRepository.currentSession() ?: run {
            openLogin()
            return
        }

        if (!OnboardingStatus.isCompleted(this)) {
            val destination = if (!OnboardingStatus.isEmergencyPermissionsDone(this)) {
                EmergencyPermissionActivity::class.java
            } else {
                OnboardingChecklistActivity::class.java
            }
            startActivity(
                Intent(this, destination)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }

        if (intent.getBooleanExtra(EXTRA_APP_LOCK_VERIFIED, false)) {
            // The user just activated/verified the lock during registration.
            intent.removeExtra(EXTRA_APP_LOCK_VERIFIED)
            securityGateViewModel.appLockUnlocked = true
        }
        if (appLockManager.isLockEnabled && !securityGateViewModel.appLockUnlocked) {
            requestAppLock(PURPOSE_INITIAL_APP_LOCK)
            return
        }
        completeInitialEntry()
    }

    private fun completeInitialEntry() {
        if (securityManager.isPinSet() && !securityGateViewModel.unlocked) {
            launchSecurity(SecurityLockActivity.MODE_VERIFY, PURPOSE_INITIAL_UNLOCK)
            return
        }
        unlockedThisInstance = true
        securityGateViewModel.unlocked = true
        showMainContent()
        offerPinSetupIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        val currentGeneration = AppSessionTracker.currentBackgroundGeneration
        val returnedFromRecheck = onboardingRecheckInProgress
        if (returnedFromRecheck) {
            onboardingRecheckInProgress = false
        }
        if (returnedFromRecheck) {
            observedBackgroundGeneration = currentGeneration
        } else if (unlockedThisInstance &&
            currentGeneration > observedBackgroundGeneration &&
            pendingSecurityPurpose == null &&
            !appLockPromptActive
        ) {
            // Hanya kembali setelah aplikasi benar-benar keluar ke background yang memicu lock.
            // Perpindahan internal (Back dari menu/detail/darurat) tidak menaikkan generation.
            observedBackgroundGeneration = currentGeneration
            if (appLockManager.isLockEnabled) {
                securityGateViewModel.appLockUnlocked = false
                requestAppLock(PURPOSE_FOREGROUND_APP_LOCK)
            } else if (securityManager.isPinSet()) {
                launchSecurity(SecurityLockActivity.MODE_VERIFY, PURPOSE_FOREGROUND_UNLOCK)
            }
        } else if (currentGeneration > observedBackgroundGeneration) {
            observedBackgroundGeneration = currentGeneration
        }
        if (mainContentInitialized && pendingSecurityPurpose == null) {
            checkPermissionRevocations()
            syncWargaCrosschecksFromFirestore()
            if (::infoPanel.isInitialized && infoPanel.visibility == View.VISIBLE) {
                loadInfo()
            }
            window.decorView.post {
                maybeShowPendingWargaCrosscheck()
                maybeOpenPendingInfo()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val pendingBackgroundReturn = unlockedThisInstance &&
            AppSessionTracker.currentBackgroundGeneration > observedBackgroundGeneration
        if (mainContentInitialized && pendingSecurityPurpose == null && !appLockPromptActive &&
            !pendingBackgroundReturn
        ) {
            window.decorView.post {
                maybeOpenPendingInfo()
                maybeShowPendingWargaCrosscheck()
            }
        }
    }

    override fun onDestroy() {
        appLockPinDialog?.takeIf { it.isShowing }?.dismiss()
        appLockStatusDialog?.takeIf { it.isShowing }?.dismiss()
        wargaCrosscheckDialog?.takeIf { it.isShowing }?.dismiss()
        appLockPinDialog = null
        appLockStatusDialog = null
        wargaCrosscheckDialog = null
        super.onDestroy()
    }

    // -------------------------------------------------------------------------
    // Mandatory app lock verification (PIN / biometric)
    // -------------------------------------------------------------------------

    private fun requestAppLock(purpose: String) {
        if (appLockPromptActive || isFinishing || isDestroyed) return
        val type = appLockManager.lockType
        if (type == AppLockManager.TYPE_BIOMETRIC && AppLockManager.isBiometricAvailable(this)) {
            appLockPromptActive = true
            AppLockManager.showBiometricPrompt(
                activity = this,
                onSuccess = {
                    appLockPromptActive = false
                    if (!isFinishing && !isDestroyed) onAppLockVerified(purpose)
                },
                onError = { _, errorMessage ->
                    appLockPromptActive = false
                    if (!isFinishing && !isDestroyed) {
                        handleBiometricError(purpose, errorMessage)
                    }
                }
            )
            return
        }

        when {
            appLockManager.hasPin -> {
                val message = if (type == AppLockManager.TYPE_BIOMETRIC) {
                    "Biometrik tidak tersedia saat ini. Masukkan PIN untuk membuka dAlarm."
                } else {
                    "Masukkan PIN untuk membuka dAlarm."
                }
                showAppLockPinVerification(purpose, message)
            }
            type == AppLockManager.TYPE_BIOMETRIC -> showBiometricRetryDialog(
                purpose,
                "Sidik jari / biometrik tidak tersedia di perangkat ini."
            )
            else -> showAppLockPinSetupFallback(purpose)
        }
    }

    private fun handleBiometricError(purpose: String, errorMessage: CharSequence) {
        if (appLockManager.hasPin) {
            showAppLockPinVerification(
                purpose,
                "Biometrik belum berhasil diverifikasi. Masukkan PIN Anda untuk membuka dAlarm."
            )
        } else {
            val reason = errorMessage.toString().trim().ifEmpty { "Verifikasi biometrik dibatalkan." }
            showBiometricRetryDialog(purpose, reason)
        }
    }

    private fun showAppLockPinVerification(purpose: String, message: String) {
        if (appLockPromptActive || isFinishing || isDestroyed) return
        appLockPromptActive = true
        val dialog = appLockManager.showPinVerifyDialog(
            activity = this,
            title = "Verifikasi Keamanan",
            message = message
        ) {
            appLockPromptActive = false
            appLockPinDialog = null
            onAppLockVerified(purpose)
        }
        appLockPinDialog = dialog
        dialog.setOnDismissListener {
            if (appLockPinDialog === dialog) appLockPinDialog = null
        }
    }

    private fun showBiometricRetryDialog(purpose: String, reason: String) {
        if (appLockPromptActive || isFinishing || isDestroyed) return
        appLockPromptActive = true
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Verifikasi Keamanan")
            .setMessage(
                "$reason\n\nVerifikasi sidik jari diperlukan untuk membuka dAlarm. " +
                    "Anda juga dapat membuat PIN sebagai cadangan."
            )
            .setCancelable(false)
            .setPositiveButton("Coba Sidik Jari", null)
            .setNegativeButton("Buat PIN", null)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                dialog.dismiss()
                appLockPromptActive = false
                appLockStatusDialog = null
                requestAppLock(purpose)
            }
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
                dialog.dismiss()
                appLockPromptActive = false
                appLockStatusDialog = null
                showAppLockPinSetupFallback(purpose)
            }
        }
        appLockStatusDialog = dialog
        dialog.show()
    }

    private fun showAppLockPinSetupFallback(purpose: String) {
        if (appLockPromptActive || isFinishing || isDestroyed) return
        appLockPromptActive = true
        val dialog = appLockManager.showPinSetupDialog(
            activity = this,
            title = "Aktifkan PIN Keamanan",
            message = "Buat PIN 4–6 digit untuk membuka dAlarm."
        ) {
            appLockPromptActive = false
            appLockPinDialog = null
            onAppLockVerified(purpose)
        }
        appLockPinDialog = dialog
        dialog.setOnDismissListener {
            if (appLockPinDialog === dialog) appLockPinDialog = null
        }
    }

    private fun onAppLockVerified(purpose: String) {
        securityGateViewModel.appLockUnlocked = true
        if (purpose == PURPOSE_INITIAL_APP_LOCK || !mainContentInitialized) {
            completeInitialEntry()
        } else {
            window.decorView.post {
                maybeShowPendingWargaCrosscheck()
                maybeOpenPendingInfo()
            }
        }
    }

    private fun showMainContent() {
        if (mainContentInitialized) return
        mainContentInitialized = true
        setContentView(R.layout.activity_main)
        PoweredByFooter.bind(findViewById(R.id.footerLink))
        setupHeader()
        setupHomeActions()
        setupHistory()
        setupInfo()
        setupNavigation()
        NotificationHelper.createNotificationChannels(this)
        syncWargaCrosschecksFromFirestore()
        window.decorView.post {
            maybeShowPendingWargaCrosscheck()
            maybeOpenPendingInfo()
        }
    }

    private fun offerPinSetupIfNeeded() {
        if (securityManager.isPinSet() || appLockManager.isLockEnabled) return
        val preferences = getSharedPreferences(SECURITY_PROMPT_PREFS, MODE_PRIVATE)
        if (preferences.getBoolean(KEY_SECURITY_PROMPT_SEEN, false)) return
        preferences.edit().putBoolean(KEY_SECURITY_PROMPT_SEEN, true).apply()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Aktifkan keamanan tambahan?")
            .setMessage("Buat PIN untuk melindungi aplikasi dan konfirmasi sebelum mengirim laporan darurat.")
            .setPositiveButton("Atur PIN") { _, _ ->
                launchSecurity(SecurityLockActivity.MODE_CREATE, PURPOSE_SECURITY_SETTINGS)
            }
            .setNegativeButton("Nanti Saja", null)
            .show()
    }

    // -------------------------------------------------------------------------
    // Crosscheck warga baru (data dari share/deep link/Firestore/FCM)
    // -------------------------------------------------------------------------

    private fun syncWargaCrosschecksFromFirestore() {
        if (crosscheckFirestoreSyncStarted || !isFirebaseConfigured()) return
        crosscheckFirestoreSyncStarted = true
        wargaCrosscheckRepository.syncFromFirestore(profile) { newItems ->
            if (newItems.isEmpty()) return@syncFromFirestore
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                newItems.forEach { item ->
                    NotificationHelper.showWargaCrosscheckNotification(this, item)
                }
                maybeShowPendingWargaCrosscheck()
            }
        }
    }

    private fun maybeShowPendingWargaCrosscheck() {
        if (!::wargaCrosscheckRepository.isInitialized) return
        if (!mainContentInitialized || isFinishing || isDestroyed) return
        if (pendingSecurityPurpose != null || appLockPromptActive) return
        if (::securityManager.isInitialized && securityManager.isPinSet() &&
            !securityGateViewModel.unlocked
        ) return
        if (::appLockManager.isInitialized && appLockManager.isLockEnabled &&
            !securityGateViewModel.appLockUnlocked
        ) return
        val current = wargaCrosscheckDialog
        if (current != null && current.isShowing) return

        val next = wargaCrosscheckRepository.pending()
            .filter { it.id !in dismissedCrosscheckIds }
            .sortedByDescending { it.createdAt }
            .firstOrNull() ?: return
        showWargaCrosscheckDialog(next)
    }

    private fun showWargaCrosscheckDialog(warga: WargaCrosscheck) {
        val content = layoutInflater.inflate(R.layout.dialog_warga_crosscheck, null)
        content.findViewById<TextView>(R.id.crosscheckNama).text = warga.nama
        content.findViewById<TextView>(R.id.crosscheckAlamat).text = warga.alamat
        content.findViewById<TextView>(R.id.crosscheckWilayah).text =
            warga.wilayah.ifBlank { "Belum disebutkan" }

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(content)
            .setCancelable(true)
            .create()

        var responded = false
        fun submitResponse(response: String) {
            responded = true
            val updated = wargaCrosscheckRepository.respond(warga.id, response)
            if (updated != null) {
                NotificationHelper.cancelWargaCrosscheckNotification(this, warga.id)
                val message = if (response == WargaCrosscheck.RESPONSE_KNOWN) {
                    "Terima kasih. Konfirmasi \"Ya, Benar Kenal\" tersimpan."
                } else {
                    "Terima kasih. Konfirmasi \"Tidak Kenal / Perlu Dicek\" tersimpan."
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
            dialog.dismiss()
        }

        content.findViewById<MaterialButton>(R.id.btnCrosscheckKnown).setOnClickListener {
            submitResponse(WargaCrosscheck.RESPONSE_KNOWN)
        }
        content.findViewById<MaterialButton>(R.id.btnCrosscheckUnknown).setOnClickListener {
            submitResponse(WargaCrosscheck.RESPONSE_UNKNOWN)
        }
        content.findViewById<MaterialButton>(R.id.btnCrosscheckLater).setOnClickListener {
            dismissedCrosscheckIds.add(warga.id)
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            if (wargaCrosscheckDialog === dialog) wargaCrosscheckDialog = null
            if (!responded) dismissedCrosscheckIds.add(warga.id)
            window.decorView.post { maybeShowPendingWargaCrosscheck() }
        }
        wargaCrosscheckDialog = dialog
        dialog.show()
    }

    private fun checkPermissionRevocations() {
        if (!OnboardingStatus.isCompleted(this) || permissionWarningShowing ||
            pendingSecurityPurpose != null
        ) return
        val revoked = OnboardingStatus.findRevokedPermissions(this)
        if (revoked.isEmpty()) return

        permissionWarningShowing = true
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Periksa kembali izin dAlarm")
            .setMessage(
                "Izin yang sebelumnya aktif berubah: ${revoked.joinToString(", ")}. Alarm mungkin tidak tampil tepat waktu. Buka checklist untuk memeriksa atau mengaktifkan kembali."
            )
            .setNegativeButton("Nanti Saja", null)
            .setPositiveButton("Cek Izin Sistem / HP") { _, _ ->
                onboardingRecheckInProgress = true
                startActivity(
                    Intent(this, OnboardingChecklistActivity::class.java)
                        .putExtra(OnboardingChecklistActivity.EXTRA_RECHECK, true)
                )
            }
            .create()
        dialog.setOnDismissListener { permissionWarningShowing = false }
        dialog.show()
    }

    private fun launchSecurity(
        mode: String,
        purpose: String,
        action: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null
    ) {
        pendingSecurityPurpose = purpose
        pendingSecurityAction = action
        pendingSecurityCancelAction = onCancel
        securityLauncher.launch(
            Intent(this, SecurityLockActivity::class.java)
                .putExtra(SecurityLockActivity.EXTRA_MODE, mode)
        )
    }

    private fun setupHeader() {
        findViewById<TextView>(R.id.profileHeader).text =
            "RT ${profile.rtId.removePrefix("rt_")}  ·  ${profile.namaLengkap}\n" +
            "Group ID: ${profile.effectiveGroupId}"
        findViewById<MaterialButton>(R.id.headerMenuButton).setOnClickListener { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add(0, MENU_SECURITY, 0, "Keamanan")
                menu.add(0, MENU_PERMISSIONS, 1, "Cek Izin Sistem / HP")
                menu.add(0, MENU_THEME, 2, "Tema Tampilan")
                menu.add(0, MENU_ABOUT, 3, "Tentang")
                menu.add(0, MENU_LOGOUT, 4, "Keluar")
                setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        MENU_SECURITY -> launchSecurity(
                            SecurityLockActivity.MODE_CREATE,
                            PURPOSE_SECURITY_SETTINGS
                        )
                        MENU_PERMISSIONS -> {
                            onboardingRecheckInProgress = true
                            startActivity(
                                Intent(this@MainActivity, OnboardingChecklistActivity::class.java)
                                    .putExtra(OnboardingChecklistActivity.EXTRA_RECHECK, true)
                            )
                        }
                        MENU_THEME -> showThemePicker()
                        MENU_ABOUT -> startActivity(Intent(this@MainActivity, AboutActivity::class.java))
                        MENU_LOGOUT -> {
                            authRepository.logout()
                            openLogin()
                        }
                    }
                    true
                }
            }.show()
        }
    }

    private fun showThemePicker() {
        val themes = ThemeManager.Theme.entries
        val selectedIndex = themes.indexOf(ThemeManager.selectedTheme(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Pilih Tema")
            .setSingleChoiceItems(themes.map { it.title }.toTypedArray(), selectedIndex) { dialog, which ->
                dialog.dismiss()
                ThemeManager.setTheme(this, themes[which])
                recreate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun setupHomeActions() {
        findViewById<View>(R.id.homeUrgentButton).setOnClickListener {
            startActivity(Intent(this@MainActivity, UrgentActivity::class.java))
        }
        findViewById<View>(R.id.homeInfoButton).setOnClickListener {
            openInfoComposer()
        }
    }

    private fun isFirebaseConfigured(): Boolean = try {
        FirebaseApp.getApps(this).isNotEmpty()
    } catch (_: Exception) {
        false
    }

    private fun setupHistory() {
        homePanel = findViewById(R.id.homePanel)
        historyPanel = findViewById(R.id.historyPanel)
        historyStatus = findViewById(R.id.historyStatus)
        reportAdapter = ReportAdapter()
        findViewById<RecyclerView>(R.id.reportsRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = reportAdapter
            setHasFixedSize(false)
        }

        historyFilterButtons.clear()
        val urgentChip = findViewById<MaterialButton>(R.id.historyFilterUrgent)
        val infoChip = findViewById<MaterialButton>(R.id.historyFilterInfo)
        listOf(
            ReportAdapter.CATEGORY_DARURAT to urgentChip,
            ReportAdapter.CATEGORY_INFO to infoChip
        ).forEach { (category, chip) ->
            chip.setOnClickListener {
                reportAdapter.setCategoryFilter(category)
                updateHistoryFilterButtons()
                updateEmptyStatus()
            }
            historyFilterButtons.add(category to chip)
        }
        reportAdapter.setCategoryFilter(ReportAdapter.CATEGORY_DARURAT)
        updateHistoryFilterButtons()
        findViewById<MaterialButton>(R.id.reloadButton).setOnClickListener { loadReports() }
    }

    private fun updateHistoryFilterButtons() {
        val surface = ContextCompat.getColor(this, R.color.app_surface)
        val primary = ContextCompat.getColor(this, R.color.app_text_primary)
        val outline = ContextCompat.getColor(this, R.color.app_button_outline)
        val accentDarurat = ContextCompat.getColor(this, R.color.app_accent)
        val accentDaruratLight = ContextCompat.getColor(this, R.color.app_accent_light)
        val blue = ContextCompat.getColor(this, R.color.app_blue)
        val blueLight = ContextCompat.getColor(this, R.color.app_blue_light)
        val white = ContextCompat.getColor(this, R.color.app_on_accent)
        val current = reportAdapter.currentFilter()
        historyFilterButtons.forEach { (category, chip) ->
            val selected = category == current
            val activeColor = if (category == ReportAdapter.CATEGORY_DARURAT) {
                accentDarurat
            } else {
                blue
            }
            val activeStroke = if (category == ReportAdapter.CATEGORY_DARURAT) {
                accentDaruratLight
            } else {
                blueLight
            }
            chip.backgroundTintList = ColorStateList.valueOf(if (selected) activeColor else surface)
            chip.strokeColor = ColorStateList.valueOf(if (selected) activeStroke else outline)
            chip.setTextColor(if (selected) white else primary)
            chip.isSelected = selected
        }
    }

    private fun setupNavigation() {
        findViewById<BottomNavigationView>(R.id.bottomNavigation).setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.navigation_home -> {
                    homePanel.visibility = View.VISIBLE
                    infoPanel.visibility = View.GONE
                    historyPanel.visibility = View.GONE
                    true
                }
                R.id.navigation_info -> {
                    homePanel.visibility = View.GONE
                    infoPanel.visibility = View.VISIBLE
                    historyPanel.visibility = View.GONE
                    loadInfo()
                    true
                }
                R.id.navigation_history -> {
                    homePanel.visibility = View.GONE
                    infoPanel.visibility = View.GONE
                    historyPanel.visibility = View.VISIBLE
                    loadReports()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupInfo() {
        infoPanel = findViewById(R.id.infoPanel)
        infoStatus = findViewById(R.id.infoStatus)
        infoReloadButton = findViewById(R.id.infoReloadButton)
        infoAdapter = InfoAdapter { item -> openInfoDetail(item) }
        findViewById<RecyclerView>(R.id.infoRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = infoAdapter
            setHasFixedSize(false)
        }
        infoReloadButton.setOnClickListener { loadInfo() }
        findViewById<MaterialButton>(R.id.infoComposeButton).setOnClickListener {
            openInfoComposer()
        }
    }

    private fun loadInfo() {
        if (!::infoStatus.isInitialized) return
        infoStatus.text = "Memuat Info Lingkungan…"
        infoReloadButton.isEnabled = false
        infoRepository.loadInfo(profile.effectiveGroupId) { result ->
            runOnUiThread {
                if (!::infoReloadButton.isInitialized) return@runOnUiThread
                infoReloadButton.isEnabled = true
                result.onSuccess { items ->
                    infoAdapter.submitItems(items)
                    infoStatus.text = if (items.isEmpty()) {
                        "Belum ada Info Lingkungan untuk Group ID ${profile.effectiveGroupId}."
                    } else {
                        "${items.size} info · Group ID ${profile.effectiveGroupId} · diperbarui ${currentTime()}"
                    }
                }.onFailure { error ->
                    infoStatus.text = "Info Lingkungan gagal dimuat. Periksa koneksi lalu Muat Ulang."
                    Toast.makeText(
                        this,
                        error.message ?: "Gagal memuat Info Lingkungan.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun openInfoDetail(item: InfoItem) {
        startActivity(
            Intent(this, InfoDetailActivity::class.java).apply {
                putExtra(NotificationHelper.EXTRA_INFO_ID, item.id)
                putExtra(NotificationHelper.EXTRA_INFO_JUDUL, item.judul)
                putExtra(NotificationHelper.EXTRA_INFO_ISI, item.isi)
                putExtra(NotificationHelper.EXTRA_INFO_PENGIRIM, item.pengirimNama)
                putExtra(NotificationHelper.EXTRA_INFO_WAKTU, item.waktuKirim)
                putExtra(NotificationHelper.EXTRA_INFO_GROUP_ID, item.groupId)
                putExtra(NotificationHelper.EXTRA_INFO_JENIS, item.jenis)
            }
        )
    }

    private fun maybeOpenPendingInfo() {
        if (!mainContentInitialized || isFinishing || isDestroyed) return
        if (pendingSecurityPurpose != null || appLockPromptActive) return
        if (::securityManager.isInitialized && securityManager.isPinSet() &&
            !securityGateViewModel.unlocked
        ) return
        if (::appLockManager.isInitialized && appLockManager.isLockEnabled &&
            !securityGateViewModel.appLockUnlocked
        ) return
        val currentIntent = intent ?: return
        if (currentIntent.action != NotificationHelper.ACTION_OPEN_INFO &&
            !currentIntent.hasExtra(NotificationHelper.EXTRA_INFO_JUDUL)
        ) return

        val judul = currentIntent.getStringExtra(NotificationHelper.EXTRA_INFO_JUDUL).orEmpty()
        val isi = currentIntent.getStringExtra(NotificationHelper.EXTRA_INFO_ISI).orEmpty()
        val pengirim = currentIntent.getStringExtra(NotificationHelper.EXTRA_INFO_PENGIRIM).orEmpty()
        val jenis = currentIntent.getStringExtra(NotificationHelper.EXTRA_INFO_JENIS).orEmpty()
        val waktu = currentIntent.getLongExtra(NotificationHelper.EXTRA_INFO_WAKTU, 0L)
        val infoId = currentIntent.getStringExtra(NotificationHelper.EXTRA_INFO_ID).orEmpty()
        val groupId = currentIntent.getStringExtra(NotificationHelper.EXTRA_INFO_GROUP_ID).orEmpty()
        clearInfoIntent(currentIntent)

        if (groupId.isNotBlank() &&
            !groupId.equals(profile.effectiveGroupId, ignoreCase = true)
        ) {
            Toast.makeText(
                this,
                "Info dari Group ID lain diabaikan.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        startActivity(
            Intent(this, InfoDetailActivity::class.java).apply {
                putExtra(NotificationHelper.EXTRA_INFO_ID, infoId)
                putExtra(NotificationHelper.EXTRA_INFO_JUDUL, judul)
                putExtra(NotificationHelper.EXTRA_INFO_ISI, isi)
                putExtra(NotificationHelper.EXTRA_INFO_PENGIRIM, pengirim)
                putExtra(NotificationHelper.EXTRA_INFO_WAKTU, waktu)
                putExtra(NotificationHelper.EXTRA_INFO_GROUP_ID, groupId)
                putExtra(NotificationHelper.EXTRA_INFO_JENIS, jenis)
            }
        )
    }

    private fun clearInfoIntent(target: Intent) {
        target.action = null
        listOf(
            NotificationHelper.EXTRA_INFO_ID,
            NotificationHelper.EXTRA_INFO_JUDUL,
            NotificationHelper.EXTRA_INFO_ISI,
            NotificationHelper.EXTRA_INFO_PENGIRIM,
            NotificationHelper.EXTRA_INFO_WAKTU,
            NotificationHelper.EXTRA_INFO_GROUP_ID,
            NotificationHelper.EXTRA_INFO_JENIS
        ).forEach { target.removeExtra(it) }
    }

    private fun openInfoComposer() {
        startActivity(Intent(this@MainActivity, InfoComposerActivity::class.java))
    }

    /** Every invocation makes one explicit fetch; there is no snapshot/realtime listener. */
    private fun loadReports() {
        historyStatus.text = "Memuat riwayat laporan…"
        findViewById<MaterialButton>(R.id.reloadButton).isEnabled = false
        reportRepository.loadReports(profile.effectiveGroupId) { result ->
            runOnUiThread {
                findViewById<MaterialButton>(R.id.reloadButton).isEnabled = true
                result.onSuccess { reports ->
                    reportAdapter.submitReports(reports)
                    historyStatus.text = if (reports.isEmpty()) {
                        "Belum ada laporan untuk Group ID ${profile.effectiveGroupId}."
                    } else {
                        "${reports.size} laporan · Group ID ${profile.effectiveGroupId} · diperbarui ${currentTime()}"
                    }
                    updateEmptyStatus()
                }.onFailure { error ->
                    historyStatus.text = "Riwayat gagal dimuat. Periksa koneksi lalu tekan Muat Ulang."
                    Toast.makeText(this, error.message ?: "Gagal memuat riwayat.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun updateEmptyStatus() {
        if (!::reportAdapter.isInitialized) return
        if (reportAdapter.itemCount == 0) {
            historyStatus.text = "Tidak ada laporan pada kategori ini."
        }
    }

    private fun handleSecurityResult(resultCode: Int) {
        val purpose = pendingSecurityPurpose
        val onSuccess = pendingSecurityAction
        val onCancel = pendingSecurityCancelAction
        pendingSecurityPurpose = null
        pendingSecurityAction = null
        pendingSecurityCancelAction = null

        if (resultCode == RESULT_OK) {
            when (purpose) {
                PURPOSE_INITIAL_UNLOCK -> {
                    unlockedThisInstance = true
                    securityGateViewModel.unlocked = true
                    showMainContent()
                    offerPinSetupIfNeeded()
                    window.decorView.post { maybeOpenPendingInfo() }
                }
                PURPOSE_EMERGENCY_REPORT -> onSuccess?.invoke()
                PURPOSE_FOREGROUND_UNLOCK -> window.decorView.post {
                    maybeShowPendingWargaCrosscheck()
                    maybeOpenPendingInfo()
                }
                PURPOSE_SECURITY_SETTINGS -> {
                    unlockedThisInstance = true
                    securityGateViewModel.unlocked = true
                    Toast.makeText(this, "Pengaturan keamanan tersimpan.", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            when (purpose) {
                PURPOSE_INITIAL_UNLOCK -> launchSecurity(
                    SecurityLockActivity.MODE_VERIFY,
                    PURPOSE_INITIAL_UNLOCK
                )
                else -> onCancel?.invoke()
            }
        }
    }

    private fun currentTime(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private fun currentDateTime(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun openLogin() {
        startActivity(
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    companion object {
        const val EXTRA_APP_LOCK_VERIFIED = "app_lock_verified"
        private const val PURPOSE_INITIAL_UNLOCK = "initial_unlock"
        private const val PURPOSE_FOREGROUND_UNLOCK = "foreground_unlock"
        private const val PURPOSE_EMERGENCY_REPORT = "emergency_report"
        private const val PURPOSE_SECURITY_SETTINGS = "security_settings"
        private const val PURPOSE_INITIAL_APP_LOCK = "initial_app_lock"
        private const val PURPOSE_FOREGROUND_APP_LOCK = "foreground_app_lock"
        private const val SECURITY_PROMPT_PREFS = "dalarm_security_prompt"
        private const val KEY_SECURITY_PROMPT_SEEN = "pin_prompt_seen"
        private const val MENU_SECURITY = 1001
        private const val MENU_PERMISSIONS = 1002
        private const val MENU_ABOUT = 1003
        private const val MENU_LOGOUT = 1004
        private const val MENU_THEME = 1005
    }
}
