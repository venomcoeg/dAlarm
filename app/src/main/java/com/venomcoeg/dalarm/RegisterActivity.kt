package com.venomcoeg.dalarm

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.OnboardingStatus
import com.venomcoeg.dalarm.util.PoweredByFooter
import com.venomcoeg.dalarm.util.ScrollPickerBottomSheet
import com.venomcoeg.dalarm.util.SecurityGuard
import com.venomcoeg.dalarm.util.WilayahHelper

class RegisterActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository
    private lateinit var nikInput: TextInputEditText
    private lateinit var provinsiInput: TextInputEditText
    private lateinit var kabupatenInput: TextInputEditText
    private lateinit var kecamatanInput: TextInputEditText
    private lateinit var kelurahanInput: TextInputEditText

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
        val rt: String,
        val role: String,
        val nik: String,
        val provinsi: String,
        val kabupaten: String,
        val kecamatan: String,
        val kelurahan: String,
        val alamatKtp: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        authRepository = AuthRepository(this)
        setContentView(R.layout.activity_register)
        bindRegionFields()
        setupDropdowns()

        findViewById<MaterialButton>(R.id.registerButton).setOnClickListener { register() }
        findViewById<android.widget.TextView>(R.id.backToLoginLink).setOnClickListener { finish() }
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

    private fun setupDropdowns() {
        val rtInput = findViewById<MaterialAutoCompleteTextView>(R.id.rtInput)
        rtInput.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, listOf("rt_01", "rt_02"))
        )
        rtInput.setText("rt_01", false)

        val roleInput = findViewById<MaterialAutoCompleteTextView>(R.id.roleInput)
        roleInput.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, listOf("warga", "pengurus_rt"))
        )
        roleInput.setText("warga", false)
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
        val validationError = validate(form)
        if (validationError != null) {
            Toast.makeText(this, validationError, Toast.LENGTH_LONG).show()
            if (validationError.startsWith("NIK")) nikInput.requestFocus()
            return
        }

        if (form.role == "pengurus_rt" && authRepository.usesFirebaseBackend()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Peran pengurus perlu persetujuan")
                .setMessage("Aplikasi tidak dapat memberi hak pengurus RT kepada dirinya sendiri. Akun Firebase akan didaftarkan sebagai warga; minta admin proyek RT mengubah peran setelah memverifikasi akun.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Daftar sebagai warga") { _, _ ->
                    submitRegistration(form.copy(role = "warga"))
                }
                .show()
            return
        }

        submitRegistration(form)
    }

    private fun collectForm(nik: String): RegistrationForm = RegistrationForm(
        name = input(R.id.nameInput).trim(),
        email = input(R.id.emailInput).trim(),
        password = input(R.id.passwordInput),
        house = input(R.id.houseInput).trim(),
        wa = input(R.id.whatsappInput).trim(),
        rt = input(R.id.rtInput).trim(),
        role = input(R.id.roleInput).trim(),
        nik = nik,
        provinsi = input(R.id.provinsiInput).trim(),
        kabupaten = input(R.id.kabupatenInput).trim(),
        kecamatan = input(R.id.kecamatanInput).trim(),
        kelurahan = input(R.id.kelurahanInput).trim(),
        alamatKtp = input(R.id.alamatKtpInput).trim()
    )

    private fun validate(form: RegistrationForm): String? {
        if (!form.nik.matches(Regex("^[0-9]{16}$"))) {
            return "NIK wajib tepat 16 digit angka."
        }
        if (form.provinsi.isBlank() || form.kabupaten.isBlank() ||
            form.kecamatan.isBlank() || form.kelurahan.isBlank() || form.alamatKtp.isBlank()
        ) {
            return "Lengkapi Provinsi, Kabupaten/Kota, Kecamatan, Kelurahan/Desa, dan Alamat sesuai KTP."
        }
        return null
    }

    private fun submitRegistration(form: RegistrationForm) {
        val registerButton = findViewById<MaterialButton>(R.id.registerButton)
        registerButton.isEnabled = false
        authRepository.register(
            namaLengkap = form.name,
            email = form.email,
            password = form.password,
            nomorRumahBlok = form.house,
            nomorWa = form.wa,
            rtId = form.rt,
            role = form.role,
            nik = form.nik,
            provinsi = form.provinsi,
            kabupaten = form.kabupaten,
            kecamatan = form.kecamatan,
            kelurahan = form.kelurahan,
            alamatKtp = form.alamatKtp,
            deviceIdHash = SecurityGuard.getDeviceIdHash(this)
        ) { result ->
            runOnUiThread {
                registerButton.isEnabled = true
                result.onSuccess {
                    val destination = if (OnboardingStatus.isCompleted(this)) {
                        MainActivity::class.java
                    } else {
                        OnboardingChecklistActivity::class.java
                    }
                    startActivity(
                        Intent(this, destination)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    finish()
                }.onFailure { error ->
                    Toast.makeText(
                        this,
                        error.message ?: "Pendaftaran belum berhasil. Periksa kembali data Anda.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun input(id: Int): String =
        findViewById<android.widget.EditText>(id).text?.toString().orEmpty()
}
