package com.findback.app.presentation.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.resume

enum class LocationIssue { PERMISSION, DISABLED, TIMEOUT }
class LocationUnavailable(val issue: LocationIssue): Exception()

/** Foreground, one-shot requests; all losing providers are cancelled. */
object CurrentLocation {
    fun hasPermission(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    internal fun usable(location: Location, nowNanos: Long = SystemClock.elapsedRealtimeNanos()): Boolean {
        val age = nowNanos-location.elapsedRealtimeNanos
        return location.latitude.isFinite() && location.longitude.isFinite() && location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0 && location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy in 0f..10000f && location.elapsedRealtimeNanos>0 && age in 0..120_000_000_000L
    }
    @SuppressLint("MissingPermission")
    suspend fun get(context: Context): Location = coroutineScope {
        if (!hasPermission(context))throw LocationUnavailable(LocationIssue.PERMISSION)
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(manager))throw LocationUnavailable(LocationIssue.DISABLED)
        val precise = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter {provider -> (provider != LocationManager.GPS_PROVIDER || precise) && runCatching {manager.isProviderEnabled(provider)}.getOrDefault(false)}
        providers.mapNotNull {runCatching {manager.getLastKnownLocation(it)}.getOrNull()}.filter {usable(it)}.minByOrNull {it.accuracy}?.let {return@coroutineScope it}
        val results = Channel<Location>(Channel.CONFLATED)
        suspend fun deliver(block: suspend () -> Location?) {
            try {block()?.takeIf {usable(it)}?.let {results.send(it)}} catch (e: CancellationException) {throw e} catch (_: Exception) { /* Another provider can still succeed. */ }
        }
        val jobs = providers.map {provider -> launch {deliver {
                    suspendCancellableCoroutine<Location?> {continuation ->
                        val cancellation = CancellationSignal();continuation.invokeOnCancellation {cancellation.cancel()}
                        try {LocationManagerCompat.getCurrentLocation(manager, provider, cancellation, ContextCompat.getMainExecutor(context)) {point -> if (continuation.isActive)continuation.resume(point)}}
                        catch (_: Exception) {if (continuation.isActive)continuation.resume(null)}
                    }
        }}}.toMutableList()
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS)jobs += launch {deliver {
                val token = CancellationTokenSource()
                try {val request = CurrentLocationRequest.Builder().setPriority(if (precise)Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY).setMaxUpdateAgeMillis(120000).setDurationMillis(25000).build();LocationServices.getFusedLocationProviderClient(context).getCurrentLocation(request, token.token).await()}
                finally {token.cancel()}
        }}
        try {withTimeoutOrNull(25000) {results.receive()} ?: throw LocationUnavailable(LocationIssue.TIMEOUT)} finally {jobs.forEach {it.cancel()};results.close()}
    }
}
