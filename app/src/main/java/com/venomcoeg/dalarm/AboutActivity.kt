package com.venomcoeg.dalarm

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.venomcoeg.dalarm.data.ThemeManager
import com.venomcoeg.dalarm.util.DeveloperInfo

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        findViewById<TextView>(R.id.aboutAppName).text = DeveloperInfo.APPLICATION_NAME
        findViewById<TextView>(R.id.aboutDescription).text =
            "${DeveloperInfo.APPLICATION_DESCRIPTION}. Proyek open-source ini membantu warga berbagi laporan dan menerima peringatan darurat dengan pendekatan event-driven yang hemat baterai. dAlarm tidak menjalankan service 24 jam atau polling."
        findViewById<TextView>(R.id.aboutVersion).text = "Versi ${appVersion()}"
        val themeLabel = findViewById<TextView>(R.id.currentThemeLabel)
        themeLabel.text = "Tema aktif: ${ThemeManager.selectedTheme(this).title}"
        findViewById<MaterialButton>(R.id.changeThemeButton).setOnClickListener {
            val themes = ThemeManager.Theme.values()
            val selectedIndex = themes.indexOf(ThemeManager.selectedTheme(this))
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
        findViewById<TextView>(R.id.developerName).text = DeveloperInfo.DEVELOPER_NAME
        findViewById<TextView>(R.id.githubInfo).text = "GitHub: ${DeveloperInfo.GITHUB_URL.removePrefix("https://")}"
        findViewById<TextView>(R.id.licenseInfo).text = "Lisensi: ${DeveloperInfo.LICENSE_NAME}"
        findViewById<TextView>(R.id.developerNotice).text = DeveloperInfo.PROJECT_NOTICE
        findViewById<MaterialButton>(R.id.openGithubButton).setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DeveloperInfo.GITHUB_URL)))
            } catch (_: Exception) {
                Toast.makeText(this, "Tidak ada aplikasi browser yang dapat dibuka.", Toast.LENGTH_LONG).show()
            }
        }
        findViewById<MaterialButton>(R.id.aboutBackButton).setOnClickListener { finish() }
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
}
