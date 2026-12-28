package com.example.engine

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs

data class SavedGpsPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val label: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class HardwareMeshSnapshot(
    val gpsActive: Boolean = false,
    val hasGpsFix: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitudeMeters: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val speedMps: Float = 0f,
    val savedTrail: List<SavedGpsPoint> = emptyList(),
    val gpsNote: String = "GPS standby (runtime permission gated)",
    val btActive: Boolean = false,
    val btEnabled: Boolean = false,
    val btPairedCount: Int = 0,
    val btNote: String = "Bluetooth standby",
    val hasDepthLidarSensor: Boolean = false,
    val depthSensorLabel: String = "Not probed yet"
) {
    fun coarseGeohash(precision: Int = MeshSecurityAndGeo.DEFAULT_GEOHASH_PRECISION): String =
        if (hasGpsFix) MeshSecurityAndGeo.quantizeGeohash(latitude, longitude, precision) else ""

    fun meshSummary(): String = buildString {
        if (hasGpsFix) {
            append("Cell ${coarseGeohash()} (±${accuracyMeters.toInt()}m)")
        } else {
            append("GPS off")
        }
        append(" · ")
        append(if (btActive && btEnabled) "BT on ($btPairedCount paired)" else "BT off")
        append(" · ")
        append(if (hasDepthLidarSensor) "Depth/ToF present" else "No LiDAR/Depth")
    }
}

/**
 * Honest, permission-gated hardware telemetry bridge for GPS, Bluetooth paired status, and
 * real Camera2 Depth/LiDAR capability probing. Zero fake coordinates, zero fabricated depth data,
 * and zero background location permissions (Play Creator Program compliant).
 */
class HardwareMeshTelemetry(private val context: Context) {

    private val _snapshot = MutableStateFlow(HardwareMeshSnapshot())
    val snapshot: StateFlow<HardwareMeshSnapshot> = _snapshot.asStateFlow()

    private var locationListener: LocationListener? = null
    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val trailFile: File = File(context.filesDir, "saved_gps_trail.json")

    init {
        loadSavedTrail()
        probeDepthLidarHardware()
    }

    private fun loadSavedTrail() {
        runCatching {
            if (!trailFile.exists()) return
            val arr = JSONArray(trailFile.readText(Charsets.UTF_8))
            val loaded = mutableListOf<SavedGpsPoint>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                loaded += SavedGpsPoint(
                    latitude = o.optDouble("lat", 0.0),
                    longitude = o.optDouble("lon", 0.0),
                    altitudeMeters = o.optDouble("alt", 0.0),
                    accuracyMeters = o.optDouble("acc", 0.0).toFloat(),
                    label = o.optString("label", ""),
                    timestampMs = o.optLong("ts", 0L)
                )
            }
            val latest = loaded.lastOrNull()
            _snapshot.value = _snapshot.value.copy(
                savedTrail = loaded,
                hasGpsFix = latest != null,
                latitude = latest?.latitude ?: 0.0,
                longitude = latest?.longitude ?: 0.0,
                altitudeMeters = latest?.altitudeMeters ?: 0.0,
                accuracyMeters = latest?.accuracyMeters ?: 0f,
                gpsNote = if (latest != null) "Loaded ${loaded.size} saved GPS point(s)" else "GPS standby (runtime permission gated)"
            )
        }
    }

    private fun persistTrail(points: List<SavedGpsPoint>) {
        runCatching {
            val arr = JSONArray()
            points.takeLast(120).forEach { p ->
                arr.put(JSONObject().apply {
                    put("lat", p.latitude)
                    put("lon", p.longitude)
                    put("alt", p.altitudeMeters)
                    put("acc", p.accuracyMeters.toDouble())
                    put("label", p.label.take(40))
                    put("ts", p.timestampMs)
                })
            }
            AtomicFileStore.writeTextAtomic(trailFile, arr.toString(), Charsets.UTF_8)
        }
    }

    fun dropSavedPin(label: String = "Pin"): Boolean {
        val cur = _snapshot.value
        if (!cur.hasGpsFix) return false
        val pt = SavedGpsPoint(
            latitude = cur.latitude,
            longitude = cur.longitude,
            altitudeMeters = cur.altitudeMeters,
            accuracyMeters = cur.accuracyMeters,
            label = label.ifBlank { "Pin ${cur.savedTrail.size + 1}" },
            timestampMs = System.currentTimeMillis()
        )
        val next = (cur.savedTrail + pt).takeLast(120)
        persistTrail(next)
        _snapshot.value = cur.copy(savedTrail = next, gpsNote = "Saved GPS pin (${next.size} total)")
        return true
    }

    fun clearSavedTrail() {
        runCatching { if (trailFile.exists()) trailFile.delete() }
        _snapshot.value = _snapshot.value.copy(savedTrail = emptyList(), gpsNote = "Cleared saved GPS trail")
    }

    /** Real Camera2 hardware probe for DEPTH_OUTPUT (ToF / LiDAR). Reports honestly if absent (e.g. Galaxy A16). */
    fun probeDepthLidarHardware() {
        val (hasDepth, label) = runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return@runCatching false to "Camera service unavailable"
            var found = false
            var info = "Depth/LiDAR: Not present on this device"
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                if (caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT)) {
                    found = true
                    info = "Depth/ToF sensor detected (camera #$id)"
                    break
                }
            }
            found to info
        }.getOrDefault(false to "Depth/LiDAR probe unavailable")

        _snapshot.value = _snapshot.value.copy(
            hasDepthLidarSensor = hasDepth,
            depthSensorLabel = label
        )
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBluetoothPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    @SuppressLint("MissingPermission")
    fun startGps(): Boolean {
        val lm = locationManager
        if (!hasLocationPermission() || lm == null) {
            _snapshot.value = _snapshot.value.copy(
                gpsActive = false,
                gpsNote = "Location permission required for real GPS telemetry"
            )
            return false
        }
        stopGps()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                updateFromLocation(location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {
                _snapshot.value = _snapshot.value.copy(gpsNote = "GPS provider disabled in system settings")
            }
        }
        locationListener = listener
        runCatching {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
            if (providers.isEmpty()) {
                locationListener = null
                _snapshot.value = _snapshot.value.copy(
                    gpsActive = false,
                    gpsNote = "Enable Location in phone settings for GPS fix"
                )
                return false
            }
            providers.forEach { p ->
                lm.getLastKnownLocation(p)?.let { updateFromLocation(it) }
                lm.requestLocationUpdates(p, 4_000L, 2f, listener, Looper.getMainLooper())
            }
            _snapshot.value = _snapshot.value.copy(
                gpsActive = true,
                gpsNote = if (_snapshot.value.hasGpsFix) "GPS live fix active" else "Waiting for satellite/network fix…"
            )
            return true
        }.onFailure { err ->
            _snapshot.value = _snapshot.value.copy(
                gpsActive = false,
                gpsNote = "GPS error: ${err.message ?: "unavailable"}"
            )
        }
        return false
    }

    private fun updateFromLocation(loc: Location) {
        val cur = _snapshot.value
        val prev = cur.savedTrail.lastOrNull()
        val now = System.currentTimeMillis()
        val movedEnough = prev == null ||
            abs(loc.latitude - prev.latitude) >= 0.0002 ||
            abs(loc.longitude - prev.longitude) >= 0.0002 ||
            (now - prev.timestampMs) >= 30_000L
        val nextTrail = if (movedEnough) {
            (cur.savedTrail + SavedGpsPoint(
                latitude = loc.latitude,
                longitude = loc.longitude,
                altitudeMeters = loc.altitude,
                accuracyMeters = loc.accuracy,
                timestampMs = now
            )).takeLast(120).also { persistTrail(it) }
        } else cur.savedTrail

        _snapshot.value = cur.copy(
            gpsActive = true,
            hasGpsFix = true,
            latitude = loc.latitude,
            longitude = loc.longitude,
            altitudeMeters = loc.altitude,
            accuracyMeters = loc.accuracy,
            speedMps = loc.speed,
            savedTrail = nextTrail,
            gpsNote = String.format(Locale.US, "Fix ±%.0fm via %s · %d saved", loc.accuracy, loc.provider ?: "gps", nextTrail.size)
        )
    }

    fun stopGps() {
        locationListener?.let { l ->
            runCatching { locationManager?.removeUpdates(l) }
        }
        locationListener = null
        _snapshot.value = _snapshot.value.copy(
            gpsActive = false,
            gpsNote = if (_snapshot.value.hasGpsFix) "GPS paused (last fix retained)" else "GPS standby"
        )
    }

    @SuppressLint("MissingPermission")
    fun refreshBluetoothStatus(): Boolean {
        if (!hasBluetoothPermission()) {
            _snapshot.value = _snapshot.value.copy(
                btActive = false,
                btNote = "Bluetooth permission required (Android 12+)"
            )
            return false
        }
        return runCatching {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter == null) {
                _snapshot.value = _snapshot.value.copy(
                    btActive = false,
                    btEnabled = false,
                    btNote = "No Bluetooth adapter present"
                )
                return false
            }
            val enabled = adapter.isEnabled
            val paired = if (enabled) runCatching { adapter.bondedDevices?.size ?: 0 }.getOrDefault(0) else 0
            _snapshot.value = _snapshot.value.copy(
                btActive = true,
                btEnabled = enabled,
                btPairedCount = paired,
                btNote = if (enabled) "Bluetooth ON · $paired paired device(s)" else "Bluetooth radio is turned off"
            )
            true
        }.getOrElse { err ->
            _snapshot.value = _snapshot.value.copy(
                btActive = false,
                btNote = "Bluetooth unavailable: ${err.message ?: "error"}"
            )
            false
        }
    }

    fun stopAll() {
        stopGps()
    }
}
