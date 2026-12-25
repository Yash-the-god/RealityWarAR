package com.realitywar.ar.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.realitywar.ar.data.GameSettingsStore

/**
 * Privacy-first optional location intelligence for nearby room discovery metadata.
 * Never requests background location and NEVER feeds GPS into AR 3D coordinates.
 */
object LocationDiscoveryHelper {
    @SuppressLint("MissingPermission")
    fun getCoarseZoneTag(context: Context): String {
        if (!GameSettingsStore.locationTagEnabled) return "LOCATION SHARING: OFF (PRIVATE)"
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return "LOCATION: PERMISSION NOT GRANTED"

        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            if (loc != null) {
                // Round to ~1.1km coarse grid for player privacy
                val lat = "%.2f".format(loc.latitude)
                val lon = "%.2f".format(loc.longitude)
                "COARSE ZONE: $lat, $lon (±${loc.accuracy.toInt()}m)"
            } else {
                "COARSE ZONE: SEARCHING NETWORK..."
            }
        } catch (_: Throwable) {
            "COARSE ZONE: UNAVAILABLE"
        }
    }
}
