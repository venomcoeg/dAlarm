package com.venomcoeg.dalarm.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * One-shot location lookup used only while sending a report.
 * No background service, polling, or persistent location listener is created.
 */
object OneShotLocation {
    private const val TIMEOUT_MS = 2_500L
    private val lastKnownProviders = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    fun fetch(context: Context, onResult: (Location?) -> Unit) {
        if (!hasPermission(context)) {
            onResult(null)
            return
        }
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (locationManager == null) {
            onResult(null)
            return
        }

        val lastKnown = lastKnownProviders
            .mapNotNull { provider -> safeLastKnownLocation(locationManager, provider) }
            .maxByOrNull { it.time }
        if (lastKnown != null) {
            onResult(lastKnown)
            return
        }

        val provider = chooseCurrentProvider(context, locationManager)
        if (provider == null) {
            onResult(null)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            requestCurrentLocation(context, locationManager, provider, onResult)
        } else {
            @Suppress("DEPRECATION")
            requestSingleUpdate(locationManager, provider, onResult)
        }
    }

    private fun chooseCurrentProvider(context: Context, locationManager: LocationManager): String? {
        val gpsEnabled = safeIsProviderEnabled(locationManager, LocationManager.GPS_PROVIDER)
        val networkEnabled = safeIsProviderEnabled(locationManager, LocationManager.NETWORK_PROVIDER)
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return when {
            gpsEnabled && fineGranted -> LocationManager.GPS_PROVIDER
            networkEnabled -> LocationManager.NETWORK_PROVIDER
            gpsEnabled -> LocationManager.GPS_PROVIDER
            else -> null
        }
    }

    private fun safeLastKnownLocation(locationManager: LocationManager, provider: String): Location? =
        try {
            locationManager.getLastKnownLocation(provider)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun safeIsProviderEnabled(locationManager: LocationManager, provider: String): Boolean =
        try {
            locationManager.isProviderEnabled(provider)
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: SecurityException) {
            false
        }

    private fun requestCurrentLocation(
        context: Context,
        locationManager: LocationManager,
        provider: String,
        onResult: (Location?) -> Unit
    ) {
        val handler = Handler(Looper.getMainLooper())
        val cancellationSignal = CancellationSignal()
        var completed = false
        fun finish(location: Location?) {
            if (completed) return
            completed = true
            handler.removeCallbacksAndMessages(null)
            try {
                cancellationSignal.cancel()
            } catch (_: Exception) {
                // Cancellation is best-effort cleanup.
            }
            onResult(location)
        }

        handler.postDelayed({ finish(null) }, TIMEOUT_MS)
        try {
            locationManager.getCurrentLocation(
                provider,
                cancellationSignal,
                ContextCompat.getMainExecutor(context)
            ) { location -> finish(location) }
        } catch (_: SecurityException) {
            finish(null)
        } catch (_: IllegalArgumentException) {
            finish(null)
        }
    }

    @Suppress("DEPRECATION")
    private fun requestSingleUpdate(
        locationManager: LocationManager,
        provider: String,
        onResult: (Location?) -> Unit
    ) {
        val handler = Handler(Looper.getMainLooper())
        var completed = false
        lateinit var listener: LocationListener
        fun finish(location: Location?) {
            if (completed) return
            completed = true
            handler.removeCallbacksAndMessages(null)
            try {
                locationManager.removeUpdates(listener)
            } catch (_: SecurityException) {
                // Cleanup must not crash if permission was revoked mid-request.
            }
            onResult(location)
        }

        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                finish(location)
            }

            override fun onProviderDisabled(provider: String) {
                finish(null)
            }

            override fun onProviderEnabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        handler.postDelayed({ finish(null) }, TIMEOUT_MS)
        try {
            locationManager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            finish(null)
        } catch (_: IllegalArgumentException) {
            finish(null)
        }
    }
}
