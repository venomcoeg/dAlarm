package com.venomcoeg.dalarm

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.venomcoeg.dalarm.alarm.NotificationHelper
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Full-screen alert surface. Deliberately does not run the PIN/biometric gate. */
class AlarmActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var activeRingtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var deadlineElapsed = 0L
    private var feedbackStopped = false
    private var reportCategory = NotificationHelper.CATEGORY_INFO
    private var reportLatitude: Double? = null
    private var reportLongitude: Double? = null

    private val ringtoneRepeater = object : Runnable {
        override fun run() {
            val ringtone = activeRingtone ?: return
            if (!ringtone.isPlaying) ringtone.play()
            handler.postDelayed(this, RINGTONE_RETRY_MS)
        }
    }

    private val timeoutTicker = object : Runnable {
        override fun run() {
            val remainingMs = (deadlineElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            val remainingSeconds = ((remainingMs + 999L) / 1_000L).toInt()
            findViewById<TextView>(R.id.alarmTimeout).text = "Auto-Timeout: ${remainingSeconds}d"
            if (remainingMs <= 0L) {
                stopAlarmFeedback()
                finish()
            } else {
                handler.postDelayed(this, TICK_INTERVAL_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockscreenWindow()
        setContentView(R.layout.activity_alarm)
        renderAlarm(intent)
        startAlarmFeedback()
        startAutoTimeout()

        findViewById<MaterialButton>(R.id.muteAlarmButton).setOnClickListener {
            stopAlarmFeedback()
            finish()
        }
        findViewById<MaterialButton>(R.id.confirmArrivalButton).setOnClickListener {
            saveAcknowledgement()
            stopAlarmFeedback()
            val coordinates = validatedCoordinates()
            if (coordinates == null) {
                Toast.makeText(
                    this,
                    "Koordinat tidak tersedia — menuju Blok/Rumah pelapor",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    this,
                    "Konfirmasi tersimpan di perangkat.",
                    Toast.LENGTH_LONG
                ).show()
                openNavigation(coordinates.first, coordinates.second)
            }
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        stopAlarmFeedback()
        feedbackStopped = false
        renderAlarm(intent)
        startAlarmFeedback()
        startAutoTimeout()
    }

    private fun configureLockscreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
    }

    private fun renderAlarm(source: Intent) {
        reportCategory = source.getStringExtra(NotificationHelper.EXTRA_CATEGORY)
            ?.lowercase(Locale.ROOT)
            ?: NotificationHelper.CATEGORY_INFO
        val (label, background, badgeColor, foreground) = categoryAppearance(reportCategory)
        findViewById<ScrollView>(R.id.alarmRoot).setBackgroundColor(background)
        findViewById<TextView>(R.id.alarmCategoryBadge).apply {
            text = label.uppercase(Locale.getDefault())
            this.background = GradientDrawable().apply {
                cornerRadius = 40f
                setColor(badgeColor)
            }
            setTextColor(foreground)
        }

        val reporter = source.getStringExtra(NotificationHelper.EXTRA_REPORTER_NAME).orEmpty()
        val reporterUid = source.getStringExtra(NotificationHelper.EXTRA_REPORTER_UID).orEmpty()
        val house = source.getStringExtra(NotificationHelper.EXTRA_HOUSE).orEmpty()
        val rtId = source.getStringExtra(NotificationHelper.EXTRA_RT_ID).orEmpty()
        val eventTime = source.getStringExtra(NotificationHelper.EXTRA_EVENT_TIME).orEmpty()
        val title = source.getStringExtra(NotificationHelper.EXTRA_TITLE).orEmpty()
        val detail = source.getStringExtra(NotificationHelper.EXTRA_DETAIL).orEmpty()
        val activationTime = source.getLongExtra(NotificationHelper.EXTRA_ACTIVATION_TIME, 0L)
            .takeIf { it > 0L } ?: System.currentTimeMillis()
        reportLatitude = source.getStringExtra(NotificationHelper.EXTRA_LATITUDE)
            ?.trim()
            ?.toDoubleOrNull()
        reportLongitude = source.getStringExtra(NotificationHelper.EXTRA_LONGITUDE)
            ?.trim()
            ?.toDoubleOrNull()

        findViewById<TextView>(R.id.alarmTitle).text = title.ifBlank { label }
        findViewById<TextView>(R.id.alarmReporter).text = reporter.ifBlank { "Warga" }
        findViewById<TextView>(R.id.alarmReporterHouse).text = buildString {
            append(NotificationHelper.blockLabel(house))
            if (rtId.isNotBlank()) {
                append(" · RT ")
                append(rtId.removePrefix("rt_"))
            }
        }
        findViewById<TextView>(R.id.alarmReporterId).text =
            "ID: ${NotificationHelper.shortReporterId(reporterUid)}"
        findViewById<TextView>(R.id.alarmActivationTime).text =
            "Aktivasi: ${formatActivationTime(activationTime)}"
        findViewById<TextView>(R.id.alarmEventTime).text = buildString {
            append("Kejadian: ")
            append(eventTime.ifBlank { "waktu tidak dicantumkan" })
            if (rtId.isNotBlank()) append("   ·   RT ${rtId.removePrefix("rt_")}")
        }
        findViewById<TextView>(R.id.alarmDetail).text = detail.ifBlank { "Periksa informasi dari warga sekitar." }
    }

    private fun formatActivationTime(timestamp: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))

    private fun validatedCoordinates(): Pair<Double, Double>? {
        val latitude = reportLatitude ?: return null
        val longitude = reportLongitude ?: return null
        if (latitude.isNaN() || longitude.isNaN()) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return latitude to longitude
    }

    private fun openNavigation(latitude: Double, longitude: Double) {
        val query = String.format(Locale.US, "%.6f,%.6f", latitude, longitude)
        try {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("google.navigation:q=$query")
                )
            )
            return
        } catch (_: ActivityNotFoundException) {
            // Google Maps is not installed; fall back to the web maps URL.
        }
        try {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/search/?api=1&query=$query")
                )
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Tidak ada aplikasi peta atau browser untuk membuka lokasi.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun categoryAppearance(category: String): CategoryAppearance = when (category) {
        NotificationHelper.CATEGORY_THEFT -> CategoryAppearance(
            "Pencurian",
            Color.rgb(112, 0, 0),
            Color.rgb(139, 0, 0),
            Color.WHITE
        )
        NotificationHelper.CATEGORY_HELP -> CategoryAppearance(
            "Pertolongan",
            Color.rgb(150, 48, 14),
            Color.rgb(230, 74, 25),
            Color.WHITE
        )
        NotificationHelper.CATEGORY_WARNING -> CategoryAppearance(
            "Waspada",
            Color.rgb(116, 79, 0),
            Color.rgb(249, 168, 37),
            Color.rgb(48, 38, 0)
        )
        NotificationHelper.CATEGORY_GATHERING -> CategoryAppearance(
            "Kumpulan",
            Color.rgb(18, 76, 132),
            Color.rgb(25, 118, 210),
            Color.WHITE
        )
        else -> CategoryAppearance(
            "Info",
            Color.rgb(42, 83, 48),
            Color.rgb(96, 125, 95),
            Color.WHITE
        )
    }

    private fun startAlarmFeedback() {
        feedbackStopped = false
        val soundUri = NotificationHelper.soundUri(this, reportCategory)
        if (soundUri != null) {
            activeRingtone = RingtoneManager.getRingtone(this, soundUri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isUrgentCategory()) {
                    isLooping = true
                }
                play()
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P && isUrgentCategory()) {
                handler.postDelayed(ringtoneRepeater, RINGTONE_RETRY_MS)
            }
        }

        if (isUrgentCategory()) {
            @Suppress("DEPRECATION")
            vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            val waveform = longArrayOf(0L, 700L, 250L, 700L, 250L, 1_000L)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(waveform, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(waveform, 0)
                }
            } catch (_: SecurityException) {
                // Missing VIBRATE permission must not stop the visual alert.
            }
        }
    }

    private fun startAutoTimeout() {
        handler.removeCallbacks(timeoutTicker)
        deadlineElapsed = SystemClock.elapsedRealtime() + AUTO_TIMEOUT_MS
        findViewById<TextView>(R.id.alarmTimeout).text = "Auto-Timeout: 45d"
        handler.postDelayed(timeoutTicker, TICK_INTERVAL_MS)
    }

    private fun stopAlarmFeedback() {
        if (feedbackStopped) return
        feedbackStopped = true
        handler.removeCallbacks(ringtoneRepeater)
        handler.removeCallbacks(timeoutTicker)
        try {
            activeRingtone?.stop()
        } catch (_: RuntimeException) {
            // Ringtone may already have stopped if the system reclaimed its audio focus.
        }
        activeRingtone = null
        try {
            vibrator?.cancel()
        } catch (_: RuntimeException) {
            // Best-effort vibration shutdown.
        }
        vibrator = null
    }

    private fun saveAcknowledgement() {
        val preferences = getSharedPreferences(ACK_PREFS, Context.MODE_PRIVATE)
        val entries = try {
            JSONArray(preferences.getString(KEY_ACKS, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }
        entries.put(
            JSONObject().apply {
                put("kategori", reportCategory)
                put("judulRingkas", intent.getStringExtra(NotificationHelper.EXTRA_TITLE).orEmpty())
                put("waktuKonfirmasi", System.currentTimeMillis())
            }
        )
        preferences.edit().putString(KEY_ACKS, entries.toString()).apply()
    }

    private fun isUrgentCategory(): Boolean =
        reportCategory == NotificationHelper.CATEGORY_THEFT ||
            reportCategory == NotificationHelper.CATEGORY_HELP ||
            reportCategory == NotificationHelper.CATEGORY_WARNING

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopAlarmFeedback()
        super.onDestroy()
    }

    private data class CategoryAppearance(
        val label: String,
        val background: Int,
        val badgeColor: Int,
        val foreground: Int
    )

    private companion object {
        const val ACK_PREFS = "dalarm_alarm_acknowledgements"
        const val KEY_ACKS = "acknowledgements_json"
        const val AUTO_TIMEOUT_MS = 45_000L
        const val TICK_INTERVAL_MS = 1_000L
        const val RINGTONE_RETRY_MS = 3_500L
    }
}
