package io.github.ninock.pocketlauncher.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/** Where the phone is, as the weather needs it: approximately. */
sealed interface LocationFix {
    data class At(val latitude: Double, val longitude: Double) : LocationFix

    /** Location access isn't given (it is asked for from Settings › Search bar, never from home). */
    data object NoPermission : LocationFix

    /** The phone's location is turned off. */
    data object Off : LocationFix

    /** No fix could be had in time. */
    data object Unknown : LocationFix
}

/** Finds the phone's location. */
fun interface LocationSource {
    suspend fun current(): LocationFix
}

/** True when the launcher may read an approximate (or precise) location. */
fun hasLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * The phone's approximate location through the platform's [LocationManager], without Play Services: the newest last
 * known location of the network, fused or passive providers when it is less than [RECENT_MS] old, else one fresh fix
 * from the network (or fused) provider within [FIX_TIMEOUT_MS], else the last known one, however old. All on the IO
 * dispatcher.
 */
class DeviceLocation(private val app: Context) : LocationSource {
    override suspend fun current(): LocationFix = withContext(Dispatchers.IO) { locate() }

    // Every call below is made only once location access is known to be given (hasLocationPermission).
    @SuppressLint("MissingPermission")
    private suspend fun locate(): LocationFix {
        if (!hasLocationPermission(app)) return LocationFix.NoPermission
        val manager = app.getSystemService(LocationManager::class.java) ?: return LocationFix.Unknown
        if (!LocationManagerCompat.isLocationEnabled(manager)) return LocationFix.Off
        val known = providers(manager, listOf(fused(), LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER))
            .mapNotNull { provider -> guarded { manager.getLastKnownLocation(provider) } }
            .maxByOrNull { it.elapsedRealtimeNanos }
        if (known != null && ageMs(known) < RECENT_MS) return known.fix()
        val provider = providers(manager, listOf(fused(), LocationManager.NETWORK_PROVIDER))
            .firstOrNull { guarded { manager.isProviderEnabled(it) } == true }
        val fresh = provider?.let { fresh(manager, it) }
        return (fresh ?: known)?.fix() ?: LocationFix.Unknown
    }

    @SuppressLint("MissingPermission")
    private suspend fun fresh(manager: LocationManager, provider: String): Location? = withTimeoutOrNull(FIX_TIMEOUT_MS) {
        suspendCancellableCoroutine<Location?> { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            try {
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, DIRECT) { location -> continuation.resume(location) }
            } catch (_: SecurityException) {
                continuation.resume(null)
            } catch (_: IllegalArgumentException) {
                continuation.resume(null)
            }
        }
    }

    /** The fused provider (Android 12+), when this phone has it; null otherwise. */
    private fun fused(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null

    private fun providers(manager: LocationManager, wanted: List<String?>): List<String> {
        val present = guarded { manager.allProviders }.orEmpty().toSet()
        return wanted.filterNotNull().filter { it in present }
    }

    private fun ageMs(location: Location): Long = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L

    private fun Location.fix(): LocationFix = LocationFix.At(latitude, longitude)

    /** [block], or null when the location service refuses (a permission taken back meanwhile, a provider gone). */
    private inline fun <T> guarded(block: () -> T): T? = try {
        block()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        /** A last known location this recent is used as it is. */
        const val RECENT_MS = 30 * 60_000L

        /** The longest a fresh fix is waited for. */
        const val FIX_TIMEOUT_MS = 15_000L

        /** Runs the location callback where it arrives: it only resumes the waiting coroutine. */
        val DIRECT = Executor { it.run() }
    }
}
