package com.venomcoeg.dalarm

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.Base64
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.widget.doAfterTextChanged
import com.google.android.gms.tasks.Tasks
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.firestore.FirebaseFirestore
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.OnboardingStatus
import com.venomcoeg.dalarm.util.AppLockManager
import com.venomcoeg.dalarm.util.FirebaseBootstrap
import com.venomcoeg.dalarm.util.PoweredByFooter
import com.venomcoeg.dalarm.util.RegistrationTokenGuard
import com.venomcoeg.dalarm.util.RtIdNormalizer
import com.venomcoeg.dalarm.util.ScrollPickerBottomSheet
import com.venomcoeg.dalarm.util.SecurityGuard
import com.venomcoeg.dalarm.util.WilayahHelper
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit

class RegisterActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository
    private lateinit var nikInput: TextInputEditText
    private lateinit var provinsiInput: TextInputEditText
    private lateinit var kabupatenInput: TextInputEditText
    private lateinit var kecamatanInput: TextInputEditText
    private lateinit var kelurahanInput: TextInputEditText
    private lateinit var adminIdInputLayout: TextInputLayout
    private lateinit var groupIdInputLayout: TextInputLayout
    private lateinit var groupIdInput: TextInputEditText
    private lateinit var tokenInputLayout: TextInputLayout
    private lateinit var tokenInput: TextInputEditText
    private lateinit var adminWaPrefs: SharedPreferences
    private lateinit var deviceIdShort: String
    private lateinit var photoPreview: ImageView
    private lateinit var photoPlaceholder: TextView

    private var cachedAdminWa = ""
    private var formattingToken = false
    private var formattingGroupId = false
    private var currentPhotoFile: File? = null
    private var currentPhotoUri: Uri? = null
    private var currentPhotoMirrored = true
    private var activationDialog: AlertDialog? = null
    private var activationPinDialog: AlertDialog? = null
    private var sendingTokenRequest = false
    private val secureRandom = SecureRandom()

    private val selfieCameraLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        handleCameraResult(result.resultCode, result.data)
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            Toast.makeText(
                this,
                "Izin kamera diperlukan untuk mengambil foto verifikasi.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private var provinces: List<WilayahHelper.Region> = emptyList()
    private var regencies: List<WilayahHelper.Region> = emptyList()
    private var districts: List<WilayahHelper.Region> = emptyList()
    private var villages: List<WilayahHelper.Region> = emptyList()

    private var selectedProvinceId = ""
    private var selectedRegencyId = ""
    private var selectedDistrictId = ""
    private var selectedVillageId = ""
    private var regencyParentId = ""
    private var districtParentId = ""
    private var villageParentId = ""

    private var manualRegionMode = false
    private var nikGeneration = 0
    private var lastNikKey = ""

    private data class RegistrationForm(
        val name: String,
        val email: String,
        val password: String,
        val house: String,
        val wa: String,
        val adminId: String,
        val rtId: String,
        val nik: String,
        val provinsi: String,
        val kabupaten: String,
        val kecamatan: String,
        val kelurahan: String,
        val alamatKtp: String,
        val groupId: String
    )

    private data class FormError(val message: String, val viewId: Int)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        authRepository = AuthRepository(this)
        setContentView(R.layout.activity_register)
        deviceIdShort = RegistrationTokenGuard.shortDeviceId(SecurityGuard.getDeviceIdHash(this))
        adminWaPrefs = getSharedPreferences(ADMIN_CONFIG_PREFS, Context.MODE_PRIVATE)
        cachedAdminWa = readCachedAdminWa()
        bindRegionFields()
        setupPhotoSection()
        restorePhotoState(savedInstanceState)
        setupTokenSection()
        refreshAdminWaCache()

        findViewById<MaterialButton>(R.id.registerButton).setOnClickListener { register() }
        findViewById<MaterialButton>(R.id.backToLoginLink).setOnClickListener { finish() }
        PoweredByFooter.bind(findViewById(R.id.footerLink))
    }

    private fun bindRegionFields() {
        nikInput = findViewById(R.id.nikInput)
        provinsiInput = findViewById(R.id.provinsiInput)
        kabupatenInput = findViewById(R.id.kabupatenInput)
        kecamatanInput = findViewById(R.id.kecamatanInput)
        kelurahanInput = findViewById(R.id.kelurahanInput)

        nikInput.doAfterTextChanged { editable ->
            val digits = editable?.toString().orEmpty().filter(Char::isDigit).take(16)
            handleNikChanged(digits)
        }
        provinsiInput.setOnClickListener { if (!manualRegionMode) openProvincePicker() }
        kabupatenInput.setOnClickListener { if (!manualRegionMode) openRegencyPicker() }
        kecamatanInput.setOnClickListener { if (!manualRegionMode) openDistrictPicker() }
        kelurahanInput.setOnClickListener { if (!manualRegionMode) openVillagePicker() }
    }

    // -------------------------------------------------------------------------
    // Foto verifikasi (kamera langsung, tanpa galeri)
    // -------------------------------------------------------------------------

    private fun setupPhotoSection() {
        photoPreview = findViewById(R.id.photoPreview)
        photoPlaceholder = findViewById(R.id.photoPlaceholder)
        findViewById<MaterialButton>(R.id.takePhotoButton).setOnClickListener {
            onTakePhotoClicked()
        }
    }

    private fun restorePhotoState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            showPhotoPlaceholder()
            return
        }
        currentPhotoMirrored = savedInstanceState.getBoolean(KEY_CURRENT_PHOTO_MIRRORED, true)
        val currentPath = savedInstanceState.getString(KEY_CURRENT_PHOTO_PATH)
        val current = currentPath?.takeIf { it.isNotBlank() }?.let(::File)
        if (current != null && current.exists() && current.length() > 0L) {
            val uri = photoUriFor(current)
            if (uri != null) {
                currentPhotoFile = current
                currentPhotoUri = uri
                showPhotoPreview(uri)
                return
            }
        }
        showPhotoPlaceholder()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CURRENT_PHOTO_PATH, currentPhotoFile?.absolutePath)
        outState.putBoolean(KEY_CURRENT_PHOTO_MIRRORED, currentPhotoMirrored)
    }

    override fun onDestroy() {
        activationPinDialog?.takeIf { it.isShowing }?.dismiss()
        activationDialog?.takeIf { it.isShowing }?.dismiss()
        activationPinDialog = null
        activationDialog = null
        super.onDestroy()
    }

    private fun onTakePhotoClicked() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCamera() {
        try {
            val dir = File(cacheDir, CAMERA_CACHE_DIR).apply { mkdirs() }
            // Retake: remove the previous cached photo (and any orphaned captures) before opening the camera.
            currentPhotoFile?.delete()
            dir.listFiles()?.forEach { it.delete() }
            currentPhotoFile = null
            currentPhotoUri = null
            showPhotoPlaceholder()

            selfieCameraLauncher.launch(Intent(this, SelfieCameraActivity::class.java))
        } catch (_: Exception) {
            Toast.makeText(
                this,
                "Kamera tidak dapat dibuka di perangkat ini.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun handleCameraResult(resultCode: Int, data: Intent?) {
        val uri = data
            ?.takeIf { resultCode == RESULT_OK }
            ?.getStringExtra(SelfieCameraActivity.EXTRA_PHOTO_URI)
            ?.takeIf { it.isNotBlank() }
            ?.let(Uri::parse)
        val file = uri?.let(::resolveCameraFile)
        if (resultCode == RESULT_OK && uri != null && file != null &&
            file.exists() && file.length() > 0L
        ) {
            currentPhotoFile = file
            currentPhotoUri = uri
            currentPhotoMirrored = data.getBooleanExtra(
                SelfieCameraActivity.EXTRA_FRONT_CAMERA,
                true
            )
            showPhotoPreview(uri)
            Toast.makeText(this, "Foto verifikasi berhasil diambil.", Toast.LENGTH_SHORT).show()
            return
        }
        currentPhotoFile = null
        currentPhotoUri = null
        currentPhotoMirrored = true
        showPhotoPlaceholder()
        if (resultCode != RESULT_OK) {
            Toast.makeText(
                this,
                "Pengambilan foto dibatalkan. Foto kamera tetap wajib diambil.",
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(this, "Foto gagal diambil. Silakan coba lagi.", Toast.LENGTH_LONG).show()
        }
    }

    private fun resolveCameraFile(uri: Uri): File? {
        if (uri.authority != fileProviderAuthority()) return null
        val name = uri.lastPathSegment ?: return null
        if (name.isBlank() || name.contains('/') || name.contains("..")) return null
        return File(File(cacheDir, CAMERA_CACHE_DIR), name)
    }

    private fun showPhotoPreview(uri: Uri) {
        photoPreview.setImageURI(null)
        photoPreview.setImageURI(uri)
        // CameraX saves the front-camera JPEG unmirrored; mirror only the on-screen preview.
        photoPreview.scaleX = if (currentPhotoMirrored) -1f else 1f
        photoPreview.visibility = View.VISIBLE
        photoPlaceholder.visibility = View.GONE
    }

    private fun showPhotoPlaceholder() {
        photoPreview.setImageURI(null)
        photoPreview.scaleX = 1f
        photoPreview.visibility = View.GONE
        photoPlaceholder.visibility = View.VISIBLE
    }

    private fun photoUriFor(file: File): Uri? = runCatching {
        FileProvider.getUriForFile(this, fileProviderAuthority(), file)
    }.getOrNull()

    private fun fileProviderAuthority(): String = "$packageName.fileprovider"

    private fun hasValidPhoto(): Boolean {
        val file = currentPhotoFile
        return currentPhotoUri != null && file != null && file.exists() && file.length() > 0L
    }

    // -------------------------------------------------------------------------
    // Token registrasi (device-bound) + kirim pengajuan ke Admin
    // -------------------------------------------------------------------------

    private fun setupTokenSection() {
        adminIdInputLayout = findViewById(R.id.adminIdInputLayout)
        findViewById<TextInputEditText>(R.id.adminIdInput).doAfterTextChanged {
            adminIdInputLayout.error = null
        }
        findViewById<TextView>(R.id.deviceIdShortValue).text = deviceIdShort
        findViewById<MaterialButton>(R.id.copyDeviceIdButton).setOnClickListener {
            copyDeviceId()
        }
        groupIdInputLayout = findViewById(R.id.groupIdInputLayout)
        groupIdInput = findViewById(R.id.groupIdInput)
        groupIdInput.doAfterTextChanged { editable ->
            if (formattingGroupId) return@doAfterTextChanged
            val raw = editable?.toString().orEmpty()
            val formatted = formatGroupIdInput(raw)
            if (formatted != raw) {
                formattingGroupId = true
                groupIdInput.setText(formatted)
                groupIdInput.setSelection(formatted.length)
                formattingGroupId = false
            }
            groupIdInputLayout.error = null
        }
        tokenInputLayout = findViewById(R.id.tokenInputLayout)
        tokenInput = findViewById(R.id.tokenInput)
        tokenInput.doAfterTextChanged { editable ->
            if (formattingToken) return@doAfterTextChanged
            val raw = editable?.toString().orEmpty()
            val formatted = formatTokenInput(raw)
            if (formatted != raw) {
                formattingToken = true
                tokenInput.setText(formatted)
                tokenInput.setSelection(formatted.length)
                formattingToken = false
            }
            tokenInputLayout.error = null
        }
        findViewById<MaterialButton>(R.id.sendToAdminButton).setOnClickListener {
            sendTokenRequestToAdmin()
        }
    }

    private fun formatGroupIdInput(raw: String): String = raw.uppercase(Locale.ROOT)
        .filter { it in 'A'..'Z' || it in '0'..'9' }
        .take(GROUP_ID_MAX_LENGTH)

    private fun formatTokenInput(raw: String): String {
        val hex = raw.uppercase(Locale.ROOT)
            .filter { it in '0'..'9' || it in 'A'..'F' }
            .take(8)
        return if (hex.length > 4) "${hex.take(4)}-${hex.drop(4)}" else hex
    }

    private fun currentTokenInput(): String = formatTokenInput(input(R.id.tokenInput))

    private fun copyDeviceId() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            Toast.makeText(this, "Clipboard tidak tersedia.", Toast.LENGTH_SHORT).show()
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("ID Perangkat dAlarm", deviceIdShort))
        Toast.makeText(this, "ID Perangkat disalin.", Toast.LENGTH_SHORT).show()
    }

    private fun sendTokenRequestToAdmin() {
        val form = collectForm(input(R.id.nikInput).trim())
        val error = validateTokenRequest(form)
        if (error != null) {
            Toast.makeText(this, error.message, Toast.LENGTH_LONG).show()
            findViewById<View>(error.viewId)?.requestFocus()
            return
        }

        val photoUri = currentPhotoUri
        if (photoUri == null || !hasValidPhoto()) {
            Toast.makeText(
                this,
                "Ambil foto verifikasi langsung dari kamera terlebih dahulu.",
                Toast.LENGTH_LONG
            ).show()
            findViewById<View>(R.id.takePhotoButton).requestFocus()
            return
        }

        if (sendingTokenRequest) return
        sendingTokenRequest = true
        val sendButton = findViewById<MaterialButton>(R.id.sendToAdminButton)
        sendButton.isEnabled = false

        Thread {
            val pendingCode = savePendingRegistration(form)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                sendingTokenRequest = false
                sendButton.isEnabled = true
                val message = if (pendingCode != null) {
                    buildShortCodeRequestMessage(form, pendingCode)
                } else {
                    Toast.makeText(
                        this,
                        "Gagal menyimpan kode registrasi ke server (periksa koneksi internet). Mengirim format lama DALARM1...",
                        Toast.LENGTH_LONG
                    ).show()
                    buildTokenRequestMessage(form)
                }
                resolveAdminWa { adminWa ->
                    sendWhatsAppWithPhoto(photoUri, adminWa, message)
                }
            }
        }.start()
    }

    private fun buildShortCodeRequestMessage(form: RegistrationForm, rawCode: String): String = listOf(
        TOKEN_REQUEST_HEADER,
        "Nama: ${form.name}",
        "KODE: ${formatRegistrationCode(rawCode)}"
    ).joinToString("\n")

    private fun savePendingRegistration(form: RegistrationForm): String? {
        if (!FirebaseBootstrap.isFirestoreReady(applicationContext)) return null
        return runCatching {
            val firestore = FirebaseFirestore.getInstance()
            val collection = firestore.collection(FIRESTORE_PENDING_REGISTRATIONS_COLLECTION)
            var chosenCode: String? = null
            var documentRef: com.google.firebase.firestore.DocumentReference? = null
            var attempts = 0
            while (attempts < MAX_REGISTRATION_CODE_ATTEMPTS && documentRef == null) {
                attempts++
                val code = generateRegistrationCode()
                val candidate = collection.document(code)
                val snapshot = Tasks.await(
                    candidate.get(),
                    FIRESTORE_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS
                )
                if (!snapshot.exists()) {
                    chosenCode = code
                    documentRef = candidate
                }
            }
            val code = chosenCode ?: return@runCatching null
            val ref = documentRef ?: return@runCatching null
            val data = LinkedHashMap<String, Any>(buildRegistrationPayloadData(form))
            data[FIELD_CREATED_AT] = System.currentTimeMillis()
            Tasks.await(ref.set(data), FIRESTORE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            code
        }.getOrNull()
    }

    private fun generateRegistrationCode(): String {
        val chars = CharArray(REGISTRATION_CODE_LENGTH)
        for (index in chars.indices) {
            chars[index] = REGISTRATION_CODE_ALPHABET[
                secureRandom.nextInt(REGISTRATION_CODE_ALPHABET.length)
            ]
        }
        return String(chars)
    }

    private fun formatRegistrationCode(rawCode: String): String {
        val clean = rawCode.uppercase(Locale.ROOT)
            .filter { it in REGISTRATION_CODE_ALPHABET }
            .take(REGISTRATION_CODE_LENGTH)
        return if (clean.length > 4) "${clean.take(4)}-${clean.drop(4)}" else clean
    }

    private fun validateTokenRequest(form: RegistrationForm): FormError? {
        if (form.adminId.isBlank()) {
            adminIdInputLayout.error = "ID Profil Admin wajib diisi"
            return FormError("ID Profil Admin wajib diisi", R.id.adminIdInput)
        }
        adminIdInputLayout.error = null
        if (!NIK_PATTERN.matches(form.nik)) {
            return FormError("NIK wajib tepat 16 digit angka.", R.id.nikInput)
        }
        if (form.provinsi.isBlank()) {
            return FormError("Provinsi wajib diisi.", R.id.provinsiInput)
        }
        if (form.kabupaten.isBlank()) {
            return FormError("Kabupaten/Kota wajib diisi.", R.id.kabupatenInput)
        }
        if (form.kecamatan.isBlank()) {
            return FormError("Kecamatan wajib diisi.", R.id.kecamatanInput)
        }
        if (form.kelurahan.isBlank()) {
            return FormError("Kelurahan/Desa wajib diisi.", R.id.kelurahanInput)
        }
        if (form.alamatKtp.isBlank()) {
            return FormError("Alamat sesuai KTP wajib diisi.", R.id.alamatKtpInput)
        }
        if (form.rtId.isBlank()) {
            return FormError(
                "RT wajib dicantumkan pada Alamat KTP atau Nomor Rumah / Blok (contoh: RT 006).",
                R.id.alamatKtpInput
            )
        }
        if (form.name.isBlank()) {
            return FormError("Nama Lengkap wajib diisi.", R.id.nameInput)
        }
        if (!hasValidPhoto()) {
            return FormError(
                "Ambil foto verifikasi langsung dari kamera terlebih dahulu.",
                R.id.takePhotoButton
            )
        }
        return null
    }

    private fun buildTokenRequestMessage(form: RegistrationForm): String = listOf(
        TOKEN_REQUEST_HEADER,
        "ID Profil Admin: ${form.adminId}",
        "Nama: ${form.name}",
        "NIK: ${form.nik}",
        "Provinsi: ${form.provinsi}",
        "Kabupaten: ${form.kabupaten}",
        "Kecamatan: ${form.kecamatan}",
        "Kelurahan: ${form.kelurahan}",
        "Alamat KTP: ${form.alamatKtp}",
        "Dusun / RT: ${form.rtId}",
        "ID Perangkat: $deviceIdShort",
        "KODE_DATA: ${buildStructuredPayload(form)}"
    ).joinToString("\n")

    private fun buildStructuredPayloadJson(form: RegistrationForm): JSONObject = JSONObject().apply {
        put("adminId", form.adminId)
        put("deviceId", deviceIdShort)
        put("nama", form.name)
        put("wa", form.wa)
        put("provinsi", form.provinsi)
        put("kabupaten", form.kabupaten)
        put("kecamatan", form.kecamatan)
        put("kelurahan", form.kelurahan)
        put("rt", RtIdNormalizer.normalize(form.rtId).ifEmpty { form.rtId })
        put("alamatKtp", form.alamatKtp)
        put("nik", form.nik)
    }

    private fun buildRegistrationPayloadData(form: RegistrationForm): Map<String, Any> {
        val json = buildStructuredPayloadJson(form)
        val data = LinkedHashMap<String, Any>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            data[key] = json.get(key)
        }
        return data
    }

    private fun buildStructuredPayload(form: RegistrationForm): String {
        val encoded = Base64.encodeToString(
            buildStructuredPayloadJson(form).toString().toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$PAYLOAD_PREFIX$encoded"
    }

    private fun normalizeAdminWa(raw: String): String {
        var digits = raw.filter(Char::isDigit)
        if (digits.isEmpty()) return ""
        if (digits.startsWith("0")) {
            digits = "62" + digits.trimStart('0')
        } else if (digits.startsWith("8")) {
            digits = "62$digits"
        }
        return if (ADMIN_WA_PATTERN.matches(digits)) digits else ""
    }

    private fun readCachedAdminWa(): String =
        normalizeAdminWa(adminWaPrefs.getString(KEY_ADMIN_WA, "").orEmpty())

    private fun refreshAdminWaCache() {
        cachedAdminWa = readCachedAdminWa()
        if (!FirebaseBootstrap.isConfigured(applicationContext)) return
        Thread {
            val fetched = fetchAdminWaFromFirestore() ?: return@Thread
            adminWaPrefs.edit().putString(KEY_ADMIN_WA, fetched).apply()
            cachedAdminWa = fetched
        }.start()
    }

    private fun fetchAdminWaFromFirestore(): String? = runCatching {
        val snapshot = Tasks.await(
            FirebaseFirestore.getInstance()
                .collection(FIRESTORE_CONFIG_COLLECTION)
                .document(FIRESTORE_RT_MASTER_DOC)
                .get(),
            ADMIN_WA_TIMEOUT_SECONDS,
            TimeUnit.SECONDS
        )
        normalizeAdminWa(snapshot.getString(FIELD_ADMIN_WA).orEmpty())
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun resolveAdminWa(onReady: (String) -> Unit) {
        val cached = readCachedAdminWa()
        if (cached.isNotEmpty()) {
            cachedAdminWa = cached
            refreshAdminWaCache()
            onReady(cached)
            return
        }
        if (!FirebaseBootstrap.isConfigured(applicationContext)) {
            onReady(cachedAdminWa.ifEmpty { DEFAULT_ADMIN_WA })
            return
        }
        Thread {
            val fetched = fetchAdminWaFromFirestore()
            if (fetched != null) {
                adminWaPrefs.edit().putString(KEY_ADMIN_WA, fetched).apply()
                cachedAdminWa = fetched
            }
            val resolved = fetched ?: cachedAdminWa.ifEmpty { DEFAULT_ADMIN_WA }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) onReady(resolved)
            }
        }.start()
    }

    private fun sendWhatsAppWithPhoto(photoUri: Uri, adminWa: String, message: String) {
        val normalizedAdminWa = normalizeAdminWa(adminWa)
            .ifEmpty { normalizeAdminWa(DEFAULT_ADMIN_WA) }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, photoUri)
            putExtra(Intent.EXTRA_TEXT, message)
            clipData = ClipData.newUri(contentResolver, "Foto Verifikasi dAlarm", photoUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (normalizedAdminWa.isNotEmpty()) {
                val jid = "$normalizedAdminWa@s.whatsapp.net"
                putExtra("jid", jid)
                putExtra("recipient", jid)
                putExtra(Intent.EXTRA_PHONE_NUMBER, normalizedAdminWa)
            }
        }

        if (tryStartWhatsApp(shareIntent, WHATSAPP_PACKAGE)) return
        if (tryStartWhatsApp(shareIntent, WHATSAPP_BUSINESS_PACKAGE)) return

        try {
            startActivity(
                Intent.createChooser(shareIntent, "Kirim pengajuan token ke Admin")
            )
        } catch (_: Exception) {
            Toast.makeText(
                this,
                "WhatsApp tidak terpasang dan tidak ada aplikasi untuk mengirim foto.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun tryStartWhatsApp(shareIntent: Intent, packageName: String): Boolean {
        val targeted = Intent(shareIntent).setPackage(packageName)
        return try {
            startActivity(targeted)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    // -------------------------------------------------------------------------
    // NIK auto-detection (2 digits provinsi, 4 digits kabupaten/kota, 6 digits kecamatan)
    // -------------------------------------------------------------------------

    private fun handleNikChanged(digits: String) {
        if (digits.length < 2) {
            lastNikKey = ""
            return
        }
        val key = when {
            digits.length < 4 -> "${digits.take(2)}|2"
            digits.length < 6 -> "${digits.take(2)}|${digits.take(4)}|4"
            else -> "${digits.take(2)}|${digits.take(4)}|${digits.take(6)}|6"
        }
        if (key == lastNikKey) return
        lastNikKey = key

        if (digits.length < 4) {
            resetRegencySelection()
        } else if (digits.length < 6) {
            resetDistrictSelection()
        }
        if (manualRegionMode) return
        syncFromNik(digits)
    }

    private fun syncFromNik(digits: String) {
        val generation = ++nikGeneration
        val provincePrefix = digits.take(2)
        WilayahHelper.fetchProvinces(this) { provinceResult ->
            if (generation != nikGeneration) return@fetchProvinces
            val provinceList = provinceResult.getOrNull()
            if (provinceList == null) {
                enableManualRegionMode()
                return@fetchProvinces
            }
            provinces = provinceList
            val province = provinceList.firstOrNull {
                WilayahHelper.matchesNikPrefix(it.id, provincePrefix)
            } ?: return@fetchProvinces
            applyProvinceSelection(province)
            if (digits.length < 4) return@fetchProvinces

            val regencyPrefix = digits.take(4)
            WilayahHelper.fetchRegencies(this, province.id) { regencyResult ->
                if (generation != nikGeneration) return@fetchRegencies
                val regencyList = regencyResult.getOrNull()
                if (regencyList == null) {
                    enableManualRegionMode()
                    return@fetchRegencies
                }
                if (selectedProvinceId != province.id) return@fetchRegencies
                cacheRegencies(province.id, regencyList)
                val regency = regencyList.firstOrNull {
                    WilayahHelper.matchesNikPrefix(it.id, regencyPrefix)
                } ?: return@fetchRegencies
                applyRegencySelection(regency)
                if (digits.length < 6) return@fetchRegencies

                val districtPrefix = digits.take(6)
                WilayahHelper.fetchDistricts(this, regency.id) { districtResult ->
                    if (generation != nikGeneration) return@fetchDistricts
                    val districtList = districtResult.getOrNull()
                    if (districtList == null) {
                        enableManualRegionMode()
                        return@fetchDistricts
                    }
                    if (selectedRegencyId != regency.id) return@fetchDistricts
                    cacheDistricts(regency.id, districtList)
                    val district = districtList.firstOrNull {
                        WilayahHelper.matchesNikPrefix(it.id, districtPrefix)
                    } ?: return@fetchDistricts
                    applyDistrictSelection(district)
                    prefetchVillages(district.id)
                }
            }
        }
    }

    private fun applyProvinceSelection(region: WilayahHelper.Region) {
        val changed = selectedProvinceId != region.id
        selectedProvinceId = region.id
        provinsiInput.setText(region.name)
        if (changed) resetRegencySelection()
    }

    private fun applyRegencySelection(region: WilayahHelper.Region) {
        val changed = selectedRegencyId != region.id
        selectedRegencyId = region.id
        kabupatenInput.setText(region.name)
        if (changed) resetDistrictSelection()
    }

    private fun applyDistrictSelection(region: WilayahHelper.Region) {
        val changed = selectedDistrictId != region.id
        selectedDistrictId = region.id
        kecamatanInput.setText(region.name)
        if (changed) resetVillageSelection()
    }

    private fun applyVillageSelection(region: WilayahHelper.Region) {
        selectedVillageId = region.id
        kelurahanInput.setText(region.name)
    }

    private fun resetRegencySelection() {
        selectedRegencyId = ""
        kabupatenInput.setText("")
        regencies = emptyList()
        regencyParentId = ""
        resetDistrictSelection()
    }

    private fun resetDistrictSelection() {
        selectedDistrictId = ""
        kecamatanInput.setText("")
        districts = emptyList()
        districtParentId = ""
        resetVillageSelection()
    }

    private fun resetVillageSelection() {
        selectedVillageId = ""
        kelurahanInput.setText("")
        villages = emptyList()
        villageParentId = ""
    }

    private fun cacheRegencies(parentId: String, list: List<WilayahHelper.Region>) {
        if (selectedProvinceId != parentId) return
        regencyParentId = parentId
        regencies = list
    }

    private fun cacheDistricts(parentId: String, list: List<WilayahHelper.Region>) {
        if (selectedRegencyId != parentId) return
        districtParentId = parentId
        districts = list
    }

    private fun cacheVillages(parentId: String, list: List<WilayahHelper.Region>) {
        if (selectedDistrictId != parentId) return
        villageParentId = parentId
        villages = list
    }

    // -------------------------------------------------------------------------
    // Bottom-sheet pickers
    // -------------------------------------------------------------------------

    private fun openProvincePicker() {
        ensureProvinces { list ->
            if (list.isEmpty()) {
                toastWilayahKosong()
                return@ensureProvinces
            }
            ScrollPickerBottomSheet.show(
                context = this,
                title = "Pilih Provinsi",
                options = list.map { ScrollPickerBottomSheet.Option(it.id, it.name) },
                selectedId = selectedProvinceId
            ) { option ->
                val region = list.firstOrNull { it.id == option.id } ?: return@show
                nikGeneration++
                applyProvinceSelection(region)
                ensureRegencies { }
            }
        }
    }

    private fun openRegencyPicker() {
        ensureRegencies { list ->
            if (list.isEmpty()) {
                toastWilayahKosong()
                return@ensureRegencies
            }
            ScrollPickerBottomSheet.show(
                context = this,
                title = "Pilih Kabupaten / Kota",
                options = list.map { ScrollPickerBottomSheet.Option(it.id, it.name) },
                selectedId = selectedRegencyId
            ) { option ->
                val region = list.firstOrNull { it.id == option.id } ?: return@show
                nikGeneration++
                applyRegencySelection(region)
                ensureDistricts { }
            }
        }
    }

    private fun openDistrictPicker() {
        ensureDistricts { list ->
            if (list.isEmpty()) {
                toastWilayahKosong()
                return@ensureDistricts
            }
            ScrollPickerBottomSheet.show(
                context = this,
                title = "Pilih Kecamatan",
                options = list.map { ScrollPickerBottomSheet.Option(it.id, it.name) },
                selectedId = selectedDistrictId
            ) { option ->
                val region = list.firstOrNull { it.id == option.id } ?: return@show
                nikGeneration++
                applyDistrictSelection(region)
                prefetchVillages(region.id)
            }
        }
    }

    private fun openVillagePicker() {
        ensureVillages { list ->
            if (list.isEmpty()) {
                toastWilayahKosong()
                return@ensureVillages
            }
            ScrollPickerBottomSheet.show(
                context = this,
                title = "Pilih Kelurahan / Desa",
                options = list.map { ScrollPickerBottomSheet.Option(it.id, it.name) },
                selectedId = selectedVillageId
            ) { option ->
                val region = list.firstOrNull { it.id == option.id } ?: return@show
                nikGeneration++
                applyVillageSelection(region)
            }
        }
    }

    private fun ensureProvinces(onReady: (List<WilayahHelper.Region>) -> Unit) {
        if (provinces.isNotEmpty()) {
            onReady(provinces)
            return
        }
        WilayahHelper.fetchProvinces(this) { result ->
            val list = result.getOrNull()
            if (list == null) {
                enableManualRegionMode()
                return@fetchProvinces
            }
            provinces = list
            onReady(list)
        }
    }

    private fun ensureRegencies(onReady: (List<WilayahHelper.Region>) -> Unit) {
        val provinceId = selectedProvinceId
        if (provinceId.isBlank()) {
            Toast.makeText(this, "Pilih provinsi terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        if (regencyParentId == provinceId && regencies.isNotEmpty()) {
            onReady(regencies)
            return
        }
        WilayahHelper.fetchRegencies(this, provinceId) { result ->
            if (selectedProvinceId != provinceId) return@fetchRegencies
            val list = result.getOrNull()
            if (list == null) {
                enableManualRegionMode()
                return@fetchRegencies
            }
            cacheRegencies(provinceId, list)
            onReady(list)
        }
    }

    private fun ensureDistricts(onReady: (List<WilayahHelper.Region>) -> Unit) {
        val regencyId = selectedRegencyId
        if (regencyId.isBlank()) {
            Toast.makeText(this, "Pilih kabupaten/kota terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        if (districtParentId == regencyId && districts.isNotEmpty()) {
            onReady(districts)
            return
        }
        WilayahHelper.fetchDistricts(this, regencyId) { result ->
            if (selectedRegencyId != regencyId) return@fetchDistricts
            val list = result.getOrNull()
            if (list == null) {
                enableManualRegionMode()
                return@fetchDistricts
            }
            cacheDistricts(regencyId, list)
            onReady(list)
        }
    }

    private fun ensureVillages(onReady: (List<WilayahHelper.Region>) -> Unit) {
        val districtId = selectedDistrictId
        if (districtId.isBlank()) {
            Toast.makeText(this, "Pilih kecamatan terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        if (villageParentId == districtId && villages.isNotEmpty()) {
            onReady(villages)
            return
        }
        WilayahHelper.fetchVillages(this, districtId) { result ->
            if (selectedDistrictId != districtId) return@fetchVillages
            val list = result.getOrNull()
            if (list == null) {
                enableManualRegionMode()
                return@fetchVillages
            }
            cacheVillages(districtId, list)
            onReady(list)
        }
    }

    /** Keeps the village list ready as soon as a district is selected. */
    private fun prefetchVillages(districtId: String) {
        if (villageParentId == districtId && villages.isNotEmpty()) return
        WilayahHelper.fetchVillages(this, districtId) { result ->
            if (selectedDistrictId != districtId) return@fetchVillages
            val list = result.getOrNull()
            if (list == null) {
                enableManualRegionMode()
                return@fetchVillages
            }
            cacheVillages(districtId, list)
        }
    }

    private fun toastWilayahKosong() {
        Toast.makeText(this, "Daftar wilayah tidak tersedia. Coba lagi nanti.", Toast.LENGTH_SHORT).show()
    }

    /** Offline/API failure fallback: unlock the region fields for manual typing. */
    private fun enableManualRegionMode() {
        if (manualRegionMode) return
        manualRegionMode = true
        Toast.makeText(
            this,
            "Data wilayah tidak dapat dimuat. Ketik nama provinsi, kabupaten/kota, kecamatan, dan kelurahan secara manual.",
            Toast.LENGTH_LONG
        ).show()
        listOf(provinsiInput, kabupatenInput, kecamatanInput, kelurahanInput).forEach { field ->
            field.setOnClickListener(null)
            field.isFocusable = true
            field.isFocusableInTouchMode = true
            field.isClickable = true
            field.isCursorVisible = true
            field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            field.setSelection(field.text?.length ?: 0)
        }
    }

    // -------------------------------------------------------------------------
    // Registration
    // -------------------------------------------------------------------------

    private fun register() {
        val nik = input(R.id.nikInput).trim()
        val form = collectForm(nik)
        val token = currentTokenInput()
        if (!RegistrationTokenGuard.verifyToken(deviceIdShort, token)) {
            val message = "Token tidak valid untuk perangkat ini. Hubungi Admin/Ketua RT."
            tokenInputLayout.error = message
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            tokenInput.requestFocus()
            return
        }
        tokenInputLayout.error = null

        val validationError = validate(form)
        if (validationError != null) {
            Toast.makeText(this, validationError, Toast.LENGTH_LONG).show()
            when {
                validationError.startsWith("ID Profil Admin") -> findViewById<View>(R.id.adminIdInput).requestFocus()
                validationError.startsWith("Password") -> findViewById<View>(R.id.passwordInput).requestFocus()
                validationError.startsWith("RT ") -> findViewById<View>(R.id.alamatKtpInput).requestFocus()
                validationError.startsWith("NIK") -> nikInput.requestFocus()
                validationError.contains("foto", ignoreCase = true) -> {
                    findViewById<View>(R.id.takePhotoButton).requestFocus()
                }
            }
            return
        }

        // Pendaftaran dari aplikasi warga selalu dikunci sebagai "warga" (tanpa pilihan peran di UI).
        submitRegistration(form, token)
    }

    private fun collectForm(nik: String): RegistrationForm = RegistrationForm(
        name = input(R.id.nameInput).trim(),
        email = input(R.id.emailInput).trim(),
        password = input(R.id.passwordInput).trim(),
        house = input(R.id.houseInput).trim(),
        wa = input(R.id.whatsappInput).trim(),
        adminId = normalizeAdminIdInput(input(R.id.adminIdInput)),
        rtId = extractRtIdFromInputs(),
        nik = nik,
        provinsi = input(R.id.provinsiInput).trim(),
        kabupaten = input(R.id.kabupatenInput).trim(),
        kecamatan = input(R.id.kecamatanInput).trim(),
        kelurahan = input(R.id.kelurahanInput).trim(),
        alamatKtp = input(R.id.alamatKtpInput).trim(),
        groupId = input(R.id.groupIdInput).trim().uppercase(Locale.ROOT)
    )

    private fun normalizeAdminIdInput(raw: String): String =
        raw.replace(Regex("\\s+"), "").uppercase(Locale.ROOT)

    private fun extractRtIdFromInputs(): String {
        val sources = listOf(R.id.alamatKtpInput, R.id.houseInput)
        for (source in sources) {
            val normalized = RtIdNormalizer.extract(input(source))
            if (normalized.isNotBlank()) return normalized
        }
        return ""
    }

    private fun validate(form: RegistrationForm): String? {
        if (form.adminId.isBlank()) {
            adminIdInputLayout.error = "ID Profil Admin wajib diisi"
            return "ID Profil Admin wajib diisi"
        }
        adminIdInputLayout.error = null
        if (form.password.length < 6) {
            findViewById<View>(R.id.passwordInput).requestFocus()
            return "Password minimal 6 karakter"
        }
        if (!NIK_PATTERN.matches(form.nik)) {
            return "NIK wajib tepat 16 digit angka."
        }
        if (!GROUP_ID_PATTERN.matches(form.groupId)) {
            groupIdInputLayout.error = "Group ID wajib 8–10 karakter huruf/angka."
            groupIdInput.requestFocus()
            return "Group ID wajib 8–10 karakter huruf/angka sesuai pesan Admin."
        }
        groupIdInputLayout.error = null
        if (form.provinsi.isBlank() || form.kabupaten.isBlank() ||
            form.kecamatan.isBlank() || form.kelurahan.isBlank() || form.alamatKtp.isBlank()
        ) {
            return "Lengkapi Provinsi, Kabupaten/Kota, Kecamatan, Kelurahan/Desa, dan Alamat sesuai KTP."
        }
        if (form.rtId.isBlank()) {
            findViewById<View>(R.id.alamatKtpInput).requestFocus()
            return "RT wajib dicantumkan pada Alamat KTP atau Nomor Rumah / Blok (contoh: RT 006)."
        }
        if (form.name.isBlank()) {
            return "Nama Lengkap wajib diisi."
        }
        if (!hasValidPhoto()) {
            return "Ambil foto verifikasi langsung dari kamera terlebih dahulu."
        }
        return null
    }

    private fun submitRegistration(form: RegistrationForm, token: String) {
        val registerButton = findViewById<MaterialButton>(R.id.registerButton)
        registerButton.isEnabled = false
        authRepository.register(
            namaLengkap = form.name,
            email = form.email,
            password = form.password,
            nomorRumahBlok = form.house,
            nomorWa = form.wa,
            adminId = form.adminId,
            rtId = form.rtId,
            nik = form.nik,
            provinsi = form.provinsi,
            kabupaten = form.kabupaten,
            kecamatan = form.kecamatan,
            kelurahan = form.kelurahan,
            alamatKtp = form.alamatKtp,
            deviceIdHash = SecurityGuard.getDeviceIdHash(this),
            deviceIdShort = deviceIdShort,
            registrationToken = token,
            groupId = form.groupId
        ) { result ->
            runOnUiThread {
                result.onSuccess {
                    // Mandatory app-lock activation before entering MainActivity.
                    showMandatoryAppLockActivation { navigateAfterRegistration() }
                }.onFailure { error ->
                    registerButton.isEnabled = true
                    Toast.makeText(
                        this,
                        error.message ?: "Pendaftaran belum berhasil. Periksa kembali data Anda.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun navigateAfterRegistration() {
        val permissionsDone = OnboardingStatus.isEmergencyPermissionsDone(this)
        val onboardingDone = OnboardingStatus.isCompleted(this)
        val destination = when {
            permissionsDone && onboardingDone -> MainActivity::class.java
            !permissionsDone -> EmergencyPermissionActivity::class.java
            else -> OnboardingChecklistActivity::class.java
        }
        val intent = Intent(this, destination)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (destination == MainActivity::class.java) {
            // The user just activated the lock, so the first MainActivity entry counts as verified.
            intent.putExtra(MainActivity.EXTRA_APP_LOCK_VERIFIED, true)
        }
        startActivity(intent)
        finish()
    }

    // -------------------------------------------------------------------------
    // Wajib aktivasi kunci aplikasi setelah registrasi berhasil
    // -------------------------------------------------------------------------

    private fun showMandatoryAppLockActivation(onActivated: () -> Unit) {
        val appLockManager = AppLockManager(this)
        val biometricAvailable = AppLockManager.isBiometricAvailable(this)
        val content = layoutInflater.inflate(R.layout.dialog_app_lock_activation, null)
        val pinButton = content.findViewById<MaterialButton>(R.id.btnCreatePin)
        val biometricButton = content.findViewById<MaterialButton>(R.id.btnEnableBiometric)
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(content)
            .setCancelable(false)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        activationDialog = dialog

        biometricButton.isEnabled = biometricAvailable
        biometricButton.alpha = if (biometricAvailable) 1f else 0.45f

        pinButton.setOnClickListener {
            if (activationPinDialog?.isShowing == true) return@setOnClickListener
            activationPinDialog = appLockManager.showPinSetupDialog(this) {
                activationPinDialog = null
                if (!isFinishing && !isDestroyed) {
                    if (activationDialog?.isShowing == true) activationDialog?.dismiss()
                    activationDialog = null
                    onActivated()
                }
            }
        }

        biometricButton.setOnClickListener {
            if (!AppLockManager.isBiometricAvailable(this)) {
                biometricButton.isEnabled = false
                biometricButton.alpha = 0.45f
                Toast.makeText(
                    this,
                    "Sidik jari / biometrik tidak tersedia di perangkat ini. Buat PIN keamanan.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            AppLockManager.showBiometricPrompt(
                activity = this,
                onSuccess = {
                    if (!isFinishing && !isDestroyed) {
                        appLockManager.enableBiometric()
                        if (activationDialog?.isShowing == true) activationDialog?.dismiss()
                        activationDialog = null
                        onActivated()
                    }
                },
                onError = { _, errorMessage ->
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this,
                            "Verifikasi biometrik belum berhasil: $errorMessage",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            )
        }

        dialog.show()
        AppLockManager.styleCardDialog(dialog)
    }

    private fun input(id: Int): String =
        findViewById<android.widget.EditText>(id).text?.toString().orEmpty()

    companion object {
        // Ganti dengan nomor WhatsApp Admin/Ketua RT default (format 628xxxxxxxxxx).
        const val DEFAULT_ADMIN_WA = "6281234567890"
        private const val ADMIN_CONFIG_PREFS = "dalarm_admin_config"
        private const val KEY_ADMIN_WA = "admin_wa"
        private const val FIRESTORE_CONFIG_COLLECTION = "config"
        private const val FIRESTORE_RT_MASTER_DOC = "rt_master"
        private const val FIELD_ADMIN_WA = "adminWa"
        private const val ADMIN_WA_TIMEOUT_SECONDS = 3L
        private const val TOKEN_REQUEST_HEADER = "[PENGAJUAN TOKEN dAlarm]"
        private const val PAYLOAD_PREFIX = "DALARM1:"
        private const val FIRESTORE_PENDING_REGISTRATIONS_COLLECTION = "pending_registrations"
        private const val FIRESTORE_TIMEOUT_SECONDS = 8L
        private const val FIELD_CREATED_AT = "createdAt"
        private const val REGISTRATION_CODE_LENGTH = 8
        private const val REGISTRATION_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val MAX_REGISTRATION_CODE_ATTEMPTS = 5
        private const val CAMERA_CACHE_DIR = "camera"
        private const val KEY_CURRENT_PHOTO_PATH = "current_photo_path"
        private const val KEY_CURRENT_PHOTO_MIRRORED = "current_photo_mirrored"
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
        const val GROUP_ID_MAX_LENGTH = 10
        private val NIK_PATTERN = Regex("^[0-9]{16}$")
        private val GROUP_ID_PATTERN = Regex("^[A-Z0-9]{8,10}$")
        private val ADMIN_WA_PATTERN = Regex("^628[0-9]{6,12}$")
    }
}
