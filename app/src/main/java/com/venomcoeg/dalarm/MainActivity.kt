package com.venomcoeg.dalarm

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.CountDownTimer
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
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
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.FirebaseApp
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.OnboardingStatus
import com.venomcoeg.dalarm.data.ReportRepository
import com.venomcoeg.dalarm.data.SecurityManager
import com.venomcoeg.dalarm.data.ThemeManager
import com.venomcoeg.dalarm.model.ReportItem
import com.venomcoeg.dalarm.model.UserProfile
import com.venomcoeg.dalarm.util.AppLockManager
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
    private lateinit var securityManager: SecurityManager
    private lateinit var appLockManager: AppLockManager
    private lateinit var securityGateViewModel: SecurityGateViewModel
    private lateinit var securityLauncher: ActivityResultLauncher<Intent>
    private lateinit var locationPermissionLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var profile: UserProfile
    private var locationPermissionAsked = false
    private var unlockedThisInstance = false
    private var mainContentInitialized = false
    private var needsForegroundUnlock = false
    private var onboardingRecheckInProgress = false
    private var permissionWarningShowing = false
    private var appLockPromptActive = false
    private var appLockPinDialog: AlertDialog? = null
    private var appLockStatusDialog: AlertDialog? = null
    private var pendingSecurityPurpose: String? = null
    private var pendingSecurityAction: (() -> Unit)? = null
    private var pendingSecurityCancelAction: (() -> Unit)? = null
    private lateinit var reportAdapter: ReportAdapter
    private lateinit var categoryFilter: Spinner
    private lateinit var historyStatus: TextView
    private lateinit var historyPanel: View
    private lateinit var homePanel: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        securityLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleSecurityResult(result.resultCode)
        }
        locationPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { _ -> }
        authRepository = AuthRepository(this)
        reportRepository = ReportRepository(this)
        securityManager = SecurityManager(this)
        appLockManager = AppLockManager(this)
        securityGateViewModel = ViewModelProvider(this)[SecurityGateViewModel::class.java]
        profile = authRepository.currentSession() ?: run {
            openLogin()
            return
        }

        if (!OnboardingStatus.isCompleted(this)) {
            startActivity(
                Intent(this, OnboardingChecklistActivity::class.java)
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
        if (onboardingRecheckInProgress) {
            onboardingRecheckInProgress = false
        } else if (needsForegroundUnlock && unlockedThisInstance && pendingSecurityPurpose == null &&
            !appLockPromptActive
        ) {
            needsForegroundUnlock = false
            if (appLockManager.isLockEnabled) {
                securityGateViewModel.appLockUnlocked = false
                requestAppLock(PURPOSE_FOREGROUND_APP_LOCK)
            } else if (securityManager.isPinSet()) {
                launchSecurity(SecurityLockActivity.MODE_VERIFY, PURPOSE_FOREGROUND_UNLOCK)
            }
        }
        if (mainContentInitialized && pendingSecurityPurpose == null) checkPermissionRevocations()
    }

    override fun onStop() {
        if (unlockedThisInstance && !appLockPromptActive &&
            (securityManager.isPinSet() || appLockManager.isLockEnabled) &&
            pendingSecurityPurpose == null && !onboardingRecheckInProgress
        ) {
            needsForegroundUnlock = true
        }
        super.onStop()
    }

    override fun onDestroy() {
        appLockPinDialog?.takeIf { it.isShowing }?.dismiss()
        appLockStatusDialog?.takeIf { it.isShowing }?.dismiss()
        appLockPinDialog = null
        appLockStatusDialog = null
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
        setupNavigation()
        NotificationHelper.createNotificationChannels(this)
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
            "RT ${profile.rtId.removePrefix("rt_")}  ·  ${profile.namaLengkap}"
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
        findViewById<View>(R.id.theftButton).setOnClickListener { showReportDialog(ReportAdapter.CATEGORY_THEFT) }
        findViewById<View>(R.id.helpButton).setOnClickListener { showReportDialog(ReportAdapter.CATEGORY_HELP) }
        findViewById<View>(R.id.warningButton).setOnClickListener { showReportDialog(ReportAdapter.CATEGORY_WARNING) }
        findViewById<View>(R.id.gatheringButton).setOnClickListener { showReportDialog(ReportAdapter.CATEGORY_GATHERING) }
        findViewById<View>(R.id.infoButton).setOnClickListener { showReportDialog(ReportAdapter.CATEGORY_INFO) }

        findViewById<MaterialButton>(R.id.testAlarmButton).apply {
            visibility = if (isFirebaseConfigured()) View.GONE else View.VISIBLE
            setOnClickListener {
                startActivity(
                    Intent(this@MainActivity, AlarmActivity::class.java).apply {
                        putExtra(NotificationHelper.EXTRA_CATEGORY, NotificationHelper.CATEGORY_THEFT)
                        putExtra(NotificationHelper.EXTRA_REPORTER_NAME, "Warga Demo")
                        putExtra(NotificationHelper.EXTRA_REPORTER_UID, profile.uid)
                        putExtra(NotificationHelper.EXTRA_HOUSE, "A-01")
                        putExtra(NotificationHelper.EXTRA_RT_ID, profile.rtId)
                        putExtra(NotificationHelper.EXTRA_EVENT_TIME, currentTime())
                        putExtra(NotificationHelper.EXTRA_ACTIVATION_TIME, System.currentTimeMillis())
                        putExtra(NotificationHelper.EXTRA_TITLE, "Tes Simulasi Alarm")
                        putExtra(NotificationHelper.EXTRA_DETAIL, "Ini adalah uji lokal tampilan, suara, getaran, dan auto-timeout alarm dAlarm.")
                        putExtra(NotificationHelper.EXTRA_LATITUDE, "-6.200000")
                        putExtra(NotificationHelper.EXTRA_LONGITUDE, "106.816666")
                    }
                )
            }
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

        categoryFilter = findViewById(R.id.categoryFilter)
        val labels = listOf("Semua kategori") + ReportAdapter.CATEGORY_CODES.map(ReportAdapter::label)
        categoryFilter.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            labels
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        categoryFilter.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                reportAdapter.setCategoryFilter(ReportAdapter.CATEGORY_CODES.getOrNull(position - 1))
                updateEmptyStatus()
            }
        }
        findViewById<MaterialButton>(R.id.reloadButton).setOnClickListener { loadReports() }
    }

    private fun setupNavigation() {
        findViewById<BottomNavigationView>(R.id.bottomNavigation).setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.navigation_home -> {
                    homePanel.visibility = View.VISIBLE
                    historyPanel.visibility = View.GONE
                    true
                }
                R.id.navigation_history -> {
                    homePanel.visibility = View.GONE
                    historyPanel.visibility = View.VISIBLE
                    loadReports()
                    true
                }
                else -> false
            }
        }
    }

    /** Every invocation makes one explicit fetch; there is no snapshot/realtime listener. */
    private fun loadReports() {
        historyStatus.text = "Memuat riwayat laporan…"
        findViewById<MaterialButton>(R.id.reloadButton).isEnabled = false
        reportRepository.loadReports(profile.rtId) { result ->
            runOnUiThread {
                findViewById<MaterialButton>(R.id.reloadButton).isEnabled = true
                result.onSuccess { reports ->
                    reportAdapter.submitReports(reports)
                    historyStatus.text = if (reports.isEmpty()) {
                        "Belum ada laporan untuk RT Anda."
                    } else {
                        "${reports.size} laporan · diperbarui ${currentTime()}"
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
        if (reportAdapter.itemCount == 0 && reportAdapter.currentFilter() != null) {
            historyStatus.text = "Tidak ada laporan pada kategori ini."
        }
    }

    private fun requestLocationPermissionIfNeeded(category: String) {
        val needsLocation = category == ReportAdapter.CATEGORY_THEFT ||
            category == ReportAdapter.CATEGORY_HELP ||
            category == ReportAdapter.CATEGORY_WARNING
        if (!needsLocation || locationPermissionAsked || OneShotLocation.hasPermission(this)) return
        locationPermissionAsked = true
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun showReportDialog(category: String) {
        val surfaceColor = ContextCompat.getColor(this, R.color.app_surface)
        val outlineColor = ContextCompat.getColor(this, R.color.app_outline)
        val textPrimary = ContextCompat.getColor(this, R.color.app_text_primary)
        val textSecondary = ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.app_text_secondary)
        )

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(16))
        }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }
        val fields = mutableMapOf<String, EditText>()
        val choices = mutableMapOf<String, MaterialAutoCompleteTextView>()

        fun outlinedLayout(label: String): TextInputLayout =
            TextInputLayout(this@MainActivity).apply {
                hint = label
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                boxBackgroundColor = surfaceColor
                boxStrokeColor = outlineColor
                boxStrokeWidth = dp(1)
                boxStrokeWidthFocused = dp(2)
                setBoxCornerRadii(
                    dp(12).toFloat(),
                    dp(12).toFloat(),
                    dp(12).toFloat(),
                    dp(12).toFloat()
                )
                setHintTextColor(textSecondary)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

        fun addTextField(
            key: String,
            label: String,
            hint: String,
            initial: String = "",
            multiline: Boolean = false
        ) {
            val inputLayout = outlinedLayout(label)
            val editText = TextInputEditText(this@MainActivity).apply {
                setText(initial)
                textSize = 16f
                minHeight = dp(if (multiline) 104 else 52)
                setTextColor(textPrimary)
                setHintTextColor(textSecondary)
                if (multiline) {
                    inputType = InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    minLines = 3
                    maxLines = 6
                    gravity = android.view.Gravity.TOP or android.view.Gravity.START
                } else {
                    inputType = InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                }
                contentDescription = hint
            }
            inputLayout.addView(
                editText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            content.addView(inputLayout)
            fields[key] = editText
        }

        fun addChoice(key: String, label: String, options: List<String>) {
            val inputLayout = outlinedLayout(label).apply {
                endIconMode = TextInputLayout.END_ICON_DROPDOWN_MENU
            }
            val dropdown = MaterialAutoCompleteTextView(this@MainActivity).apply {
                inputType = InputType.TYPE_NULL
                textSize = 16f
                minHeight = dp(52)
                setTextColor(textPrimary)
                setHintTextColor(textSecondary)
                threshold = 0
                setAdapter(
                    ArrayAdapter(
                        this@MainActivity,
                        android.R.layout.simple_list_item_1,
                        options
                    )
                )
                setText(options.firstOrNull().orEmpty(), false)
            }
            dropdown.setOnClickListener { dropdown.showDropDown() }
            dropdown.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) dropdown.showDropDown()
            }
            inputLayout.addView(
                dropdown,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            content.addView(inputLayout)
            choices[key] = dropdown
        }

        fun outlinedActionButton(label: String): MaterialButton =
            MaterialButton(this@MainActivity).apply {
                text = label
                isAllCaps = false
                textSize = 16f
                minHeight = dp(48)
                minimumHeight = dp(48)
                cornerRadius = dp(12)
                insetTop = 0
                insetBottom = 0
                setPadding(dp(12), dp(10), dp(12), dp(10))
                backgroundTintList = ColorStateList.valueOf(surfaceColor)
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(outlineColor)
                setTextColor(textPrimary)
            }

        val now = currentTime()
        when (category) {
            ReportAdapter.CATEGORY_THEFT -> {
                addTextField("time", "Jam kejadian", "HH:mm", now)
                addChoice("type", "Jenis kehilangan", listOf("Motor", "Barang", "Uang", "Lainnya"))
                addTextField("detail", "Catatan singkat", "Contoh: motor hilang di depan rumah", multiline = true)
            }
            ReportAdapter.CATEGORY_HELP -> {
                addChoice("type", "Jenis pertolongan", listOf("Medis", "Kecelakaan", "Kebakaran", "Bencana", "Lainnya"))
                addTextField("detail", "Keterangan singkat", "Apa yang terjadi dan bantuan yang dibutuhkan?", multiline = true)
            }
            ReportAdapter.CATEGORY_WARNING -> {
                addTextField("detail", "Informasi waspada", "Contoh: ada orang mencurigakan di gang X", multiline = true)
            }
            ReportAdapter.CATEGORY_GATHERING -> {
                addTextField("time", "Tanggal & jam", "Contoh: 2026-12-26 19:00", currentDateTime())
                addTextField("location", "Lokasi", "Contoh: balai warga")
                addTextField("agenda", "Agenda", "Contoh: kerja bakti")
            }
            else -> {
                addTextField("title", "Judul singkat", "Contoh: Berita Duka / Kerja Bakti")
                addTextField("detail", "Isi informasi", "Tulis informasi yang ingin disampaikan", multiline = true)
            }
        }

        val statusText = TextView(this@MainActivity).apply {
            text = "Setelah menekan Kirim, Anda memiliki 3 detik untuk membatalkan."
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.app_text_secondary))
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(2), 0, dp(12))
        }
        content.addView(statusText)

        val closeButton = outlinedActionButton("Tutup")
        val sendButton = MaterialButton(this@MainActivity).apply {
            text = "Kirim"
            isAllCaps = false
            textSize = 16f
            minHeight = dp(48)
            minimumHeight = dp(48)
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            setPadding(dp(12), dp(10), dp(12), dp(10))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@MainActivity, R.color.app_accent)
            )
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.app_on_accent))
        }
        val actionRow = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        actionRow.addView(
            closeButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        )
        actionRow.addView(
            sendButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        content.addView(actionRow)

        val dialog = MaterialAlertDialogBuilder(this@MainActivity)
            .setTitle(ReportAdapter.label(category))
            .setView(scrollView)
            .create()

        var countdownTimer: CountDownTimer? = null
        var countdownActive = false
        var securityPending = false
        var resolvedCoordinates: Pair<Double, Double>? = null
        var locationRequestId = 0

        fun beginCountdown(report: ReportItem) {
            countdownActive = true
            sendButton.isEnabled = true
            sendButton.text = "BATAL (3)"
            statusText.text = "Laporan akan dikirim. Tekan BATAL dalam 3 detik untuk membatalkan."
            countdownTimer = object : CountDownTimer(3_000L, 1_000L) {
                override fun onTick(millisUntilFinished: Long) {
                    sendButton.text = "BATAL (${ceil(millisUntilFinished / 1_000.0).toInt()})"
                }

                override fun onFinish() {
                    countdownActive = false
                    sendButton.isEnabled = false
                    sendButton.text = "Mengirim…"
                    statusText.text = "Menyimpan laporan…"
                    val finalReport = report.copy(
                        latitude = resolvedCoordinates?.first,
                        longitude = resolvedCoordinates?.second
                    )
                    reportRepository.saveReport(finalReport) { result ->
                        runOnUiThread {
                            result.onSuccess {
                                dialog.dismiss()
                                Toast.makeText(
                                    this@MainActivity,
                                    "Laporan ${ReportAdapter.label(category)} berhasil dikirim.",
                                    Toast.LENGTH_LONG
                                ).show()
                                if (historyPanel.visibility == View.VISIBLE) loadReports()
                            }.onFailure { error ->
                                sendButton.isEnabled = true
                                sendButton.text = "Kirim"
                                statusText.text = "Gagal mengirim. Periksa koneksi lalu coba lagi."
                                Toast.makeText(
                                    this@MainActivity,
                                    error.message ?: "Laporan gagal disimpan.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
            }.start()
        }

        fun startSending(report: ReportItem) {
            val requestId = ++locationRequestId
            resolvedCoordinates = null
            // Fetched once in parallel with the 3-second cancel window; failures fall back to null.
            OneShotLocation.fetch(this@MainActivity) { location ->
                if (requestId == locationRequestId) {
                    resolvedCoordinates = location?.let { it.latitude to it.longitude }
                }
            }
            beginCountdown(report)
        }

        closeButton.setOnClickListener { dialog.dismiss() }
        sendButton.setOnClickListener {
            if (countdownActive) {
                countdownTimer?.cancel()
                countdownActive = false
                locationRequestId++
                resolvedCoordinates = null
                sendButton.text = "Kirim"
                statusText.text = "Pengiriman dibatalkan. Anda dapat mengubah laporan atau menutup formulir."
                return@setOnClickListener
            }
            if (securityPending) return@setOnClickListener

            val report = buildReport(category, fields, choices)
            if (report == null) {
                statusText.text = "Mohon lengkapi bagian yang masih kosong."
                Toast.makeText(this, "Mohon lengkapi bagian yang masih kosong.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val needsSecurity = category == ReportAdapter.CATEGORY_THEFT ||
                category == ReportAdapter.CATEGORY_HELP
            if (needsSecurity) {
                securityPending = true
                sendButton.isEnabled = false
                statusText.text = "Verifikasi PIN atau sidik jari sebelum mengirim laporan darurat."
                val mode = if (securityManager.isPinSet()) {
                    SecurityLockActivity.MODE_VERIFY
                } else {
                    SecurityLockActivity.MODE_CREATE
                }
                launchSecurity(
                    mode = mode,
                    purpose = PURPOSE_EMERGENCY_REPORT,
                    action = {
                        securityPending = false
                        if (dialog.isShowing) startSending(report)
                    },
                    onCancel = {
                        securityPending = false
                        if (dialog.isShowing) {
                            sendButton.isEnabled = true
                            statusText.text = "Verifikasi dibatalkan. Verifikasi diperlukan untuk laporan darurat."
                        }
                    }
                )
                return@setOnClickListener
            }

            startSending(report)
        }
        dialog.setOnDismissListener {
            countdownTimer?.cancel()
            locationRequestId++
            resolvedCoordinates = null
            if (securityPending) {
                pendingSecurityAction = null
                pendingSecurityCancelAction = null
            }
        }
        dialog.show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        requestLocationPermissionIfNeeded(category)
    }

    private fun buildReport(
        category: String,
        fields: Map<String, EditText>,
        choices: Map<String, MaterialAutoCompleteTextView>
    ): ReportItem? {
        fun value(key: String) = fields[key]?.text?.toString()?.trim().orEmpty()
        fun choice(key: String) = choices[key]?.text?.toString()?.trim().orEmpty()

        val eventTime: String
        val title: String
        val detail: String
        when (category) {
            ReportAdapter.CATEGORY_THEFT -> {
                val time = value("time")
                val notes = value("detail")
                if (time.isBlank() || notes.isBlank()) return null
                val type = choice("type")
                eventTime = time
                title = "Pencurian: $type"
                detail = "Jenis kehilangan: $type\nCatatan: $notes"
            }
            ReportAdapter.CATEGORY_HELP -> {
                val notes = value("detail")
                if (notes.isBlank()) return null
                val type = choice("type")
                eventTime = currentTime()
                title = "Pertolongan: $type"
                detail = "Jenis pertolongan: $type\nKeterangan: $notes"
            }
            ReportAdapter.CATEGORY_WARNING -> {
                detail = value("detail")
                if (detail.isBlank()) return null
                eventTime = currentTime()
                title = "Peringatan waspada"
            }
            ReportAdapter.CATEGORY_GATHERING -> {
                val time = value("time")
                val location = value("location")
                val agenda = value("agenda")
                if (time.isBlank() || location.isBlank() || agenda.isBlank()) return null
                eventTime = time
                title = "Kumpulan warga"
                detail = "Agenda: $agenda\nLokasi: $location"
            }
            else -> {
                title = value("title")
                detail = value("detail")
                if (title.isBlank() || detail.isBlank()) return null
                eventTime = currentTime()
            }
        }

        return ReportItem(
            pelaporUid = profile.uid,
            pelaporNama = profile.namaLengkap,
            nomorRumahBlok = profile.nomorRumahBlok,
            rtId = profile.rtId,
            kategori = category,
            judulRingkas = title,
            detailIsi = detail,
            waktuKejadian = eventTime,
            timestamp = System.currentTimeMillis()
        )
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
                }
                PURPOSE_EMERGENCY_REPORT -> onSuccess?.invoke()
                PURPOSE_FOREGROUND_UNLOCK -> Unit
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
