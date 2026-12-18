package nl.aircraftwidget

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Fetches the aircraft near you, draws the map, and refreshes every widget. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val store = ctx.getSharedPreferences("aircraft", Context.MODE_PRIVATE)
        try {
            val loc = currentLocation(ctx)
            val lat = loc?.latitude ?: store.getString("lastLat", null)?.toDoubleOrNull()
            val lon = loc?.longitude ?: store.getString("lastLon", null)?.toDoubleOrNull()
            if (lat == null || lon == null) {
                saveState(ctx, null, "Geen locatie. Open de app en sta locatie toe.")
                return@withContext Result.success()
            }
            store.edit().putString("lastLat", lat.toString()).putString("lastLon", lon.toString()).apply()
            val snap = AdsbSource.fetch(lat, lon)
            MapRenderer.render(snap)?.let { bmp ->
                File(ctx.filesDir, MAP_FILE).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            } ?: File(ctx.filesDir, MAP_FILE).delete()
            saveState(ctx, snap.toJson(), null)
            Result.success()
        } catch (e: Exception) {
            // Keep the last good picture; only add a short note.
            saveState(ctx, null, "Laden mislukt, probeer ↻")
            Result.success()
        }
    }

    private suspend fun saveState(ctx: Context, json: String?, error: String?) {
        val ids = GlanceAppWidgetManager(ctx).getGlanceIds(AircraftWidget::class.java)
        ids.forEach { id ->
            updateAppWidgetState(ctx, PreferencesGlanceStateDefinition, id) { prefs ->
                prefs.toMutablePreferences().apply {
                    if (json != null) {
                        this[AircraftWidget.KEY_DATA] = json
                        this[AircraftWidget.KEY_MAP] = System.currentTimeMillis()
                    }
                    if (error != null) this[AircraftWidget.KEY_ERROR] = error else remove(AircraftWidget.KEY_ERROR)
                }
            }
        }
        AircraftWidget().updateAll(ctx)
    }

    companion object {
        const val MAP_FILE = "map.png"
        private const val PERIODIC = "aircraft-periodic"
        private const val NOW = "aircraft-now"

        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<UpdateWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
            )
        }

        fun refreshNow(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                NOW, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(net).build(),
            )
        }

        fun hasLocation(ctx: Context) =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** A fresh fix if one comes within 10 s, else the newest one the phone already has. */
        @SuppressLint("MissingPermission")
        suspend fun currentLocation(ctx: Context): Location? {
            if (!hasLocation(ctx)) return null
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = lm.getProviders(true)
            val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
            if (last != null && System.currentTimeMillis() - last.time < 5 * 60_000) return last
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val provider = when {
                    LocationManager.FUSED_PROVIDER in providers -> LocationManager.FUSED_PROVIDER
                    LocationManager.NETWORK_PROVIDER in providers -> LocationManager.NETWORK_PROVIDER
                    LocationManager.GPS_PROVIDER in providers -> LocationManager.GPS_PROVIDER
                    else -> null
                }
                if (provider != null) {
                    val fresh = withTimeoutOrNull(10_000) {
                        suspendCancellableCoroutine<Location?> { cont ->
                            val signal = CancellationSignal()
                            cont.invokeOnCancellation { signal.cancel() }
                            lm.getCurrentLocation(provider, signal, ctx.mainExecutor) { cont.resume(it) }
                        }
                    }
                    if (fresh != null) return fresh
                }
            }
            return last
        }
    }
}
