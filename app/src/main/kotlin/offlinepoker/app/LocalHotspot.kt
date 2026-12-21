package offlinepoker.app

import android.Manifest
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import offlinepoker.server.Json

/** A Wi-Fi hotspot that works without any Internet connection, unlike the one in Android's settings. */
class LocalHotspot(private val context: Context) {
    private enum class Status { UNSUPPORTED, OFF, STARTING, ON }

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    /** What the web page shows, as JSON. Read from the page's own thread. */
    @Volatile
    var description = describe(if (Build.VERSION.SDK_INT >= 26) Status.OFF else Status.UNSUPPORTED)
        private set

    private var status = Status.OFF

    /** Must be called on the main thread, once [permission] is granted. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (Build.VERSION.SDK_INT < 26 || status != Status.OFF) return
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            return update(Status.OFF, error = "PERMISSION")
        }
        if (Build.VERSION.SDK_INT in 28..32 &&
            !context.getSystemService(LocationManager::class.java).isLocationEnabled
        ) {
            return update(Status.OFF, error = "LOCATION_OFF")
        }
        update(Status.STARTING)
        try {
            context.applicationContext.getSystemService(WifiManager::class.java)
                .startLocalOnlyHotspot(Callback(), Handler(Looper.getMainLooper()))
        } catch (e: RuntimeException) {
            // SecurityException, or IllegalStateException if a request is already pending.
            Log.e("OfflinePoker", "Could not request the hotspot", e)
            update(Status.OFF, error = "FAILED")
        }
    }

    fun permissionDenied() = update(Status.OFF, error = "PERMISSION")

    fun stop() {
        if (Build.VERSION.SDK_INT >= 26) reservation?.close()
        reservation = null
    }

    @TargetApi(26)
    private inner class Callback : WifiManager.LocalOnlyHotspotCallback() {
        override fun onStarted(started: WifiManager.LocalOnlyHotspotReservation) {
            reservation = started
            val (name, password) = credentials(started)
            update(Status.ON, name, password)
        }

        override fun onStopped() {
            reservation = null
            update(Status.OFF, error = "STOPPED")
        }

        override fun onFailed(reason: Int) {
            Log.e("OfflinePoker", "The hotspot failed to start: $reason")
            // The system refuses while its own hotspot is on.
            val busy = reason == ERROR_TETHERING_DISALLOWED || reason == ERROR_INCOMPATIBLE_MODE
            update(Status.OFF, error = if (busy) "BUSY" else "FAILED")
        }
    }

    @Suppress("DEPRECATION")
    @TargetApi(26)
    private fun credentials(started: WifiManager.LocalOnlyHotspotReservation): Pair<String?, String?> =
        if (Build.VERSION.SDK_INT >= 30) {
            started.softApConfiguration.let { it.ssid to it.passphrase }
        } else {
            started.wifiConfiguration?.let { it.SSID to it.preSharedKey } ?: (null to null)
        }

    private fun update(newStatus: Status, name: String? = null, password: String? = null, error: String? = null) {
        status = newStatus
        description = describe(newStatus, name, password, error)
    }

    private fun describe(status: Status, name: String? = null, password: String? = null, error: String? = null) =
        Json.write(mapOf("status" to status, "name" to name, "password" to password, "error" to error))

    companion object {
        val permission =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
            else Manifest.permission.ACCESS_FINE_LOCATION
    }
}
