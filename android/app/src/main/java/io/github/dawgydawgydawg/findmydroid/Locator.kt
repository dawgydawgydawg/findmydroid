package io.github.dawgydawgydawg.findmydroid

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.BatteryManager
import android.os.CancellationSignal
import android.os.SystemClock
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Location without Google services: the platform LocationManager (fused, gps, network). */
object Locator {
    private val executor: Executor = Executors.newCachedThreadPool()

    fun hasFine(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasAny(ctx: Context) = hasFine(ctx) ||
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun lm(ctx: Context) = ctx.getSystemService(LocationManager::class.java)

    private fun providers(ctx: Context): List<String> {
        val lm = lm(ctx)
        return listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { lm.allProviders.contains(it) && lm.isProviderEnabled(it) }.getOrDefault(false) }
    }

    fun locationEnabled(ctx: Context) = runCatching { lm(ctx).isLocationEnabled }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): Location? {
        if (!hasAny(ctx)) return null
        val lm = lm(ctx)
        return providers(ctx).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** asks every enabled provider for a fresh fix; returns the best one within [timeoutMs] (blocking) */
    @SuppressLint("MissingPermission")
    fun current(ctx: Context, timeoutMs: Long): Location? {
        if (!hasAny(ctx)) return null
        val lm = lm(ctx)
        val provs = providers(ctx)
        if (provs.isEmpty()) return lastKnown(ctx)
        val began = SystemClock.elapsedRealtime()
        val results = java.util.Collections.synchronizedList(mutableListOf<Location>())
        val latch = CountDownLatch(provs.size)
        val signals = provs.map { CancellationSignal() }
        provs.forEachIndexed { i, p ->
            try {
                lm.getCurrentLocation(p, signals[i], executor) { loc ->
                    if (loc != null) results.add(loc)
                    latch.countDown()
                }
            } catch (e: Exception) {
                latch.countDown()
            }
        }
        // stop early once a good GPS-grade fix is in
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (latch.await(500, TimeUnit.MILLISECONDS)) break
            if (results.any { it.hasAccuracy() && it.accuracy <= 25f }) break
        }
        signals.forEach { it.cancel() }
        val fresh = best(results.toList())
        PowerLog.fix(SystemClock.elapsedRealtime() - began, fresh != null)
        return fresh ?: lastKnown(ctx)
    }

    fun best(list: List<Location>): Location? {
        if (list.isEmpty()) return null
        val newest = list.maxOf { it.time }
        // prefer accuracy among fixes from the last 2 minutes of the newest
        return list.filter { newest - it.time < 120_000 }
            .minByOrNull { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE }
    }

    /** continuous updates from every enabled provider; returns a handle to stop them */
    @SuppressLint("MissingPermission")
    fun startUpdates(ctx: Context, intervalMs: Long, listener: LocationListener): (() -> Unit)? {
        if (!hasAny(ctx)) return null
        val lm = lm(ctx)
        val req = LocationRequest.Builder(intervalMs)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .build()
        val started = providers(ctx).filter {
            runCatching { lm.requestLocationUpdates(it, req, executor, listener); true }.getOrDefault(false)
        }
        if (started.isEmpty()) return null
        return { runCatching { lm.removeUpdates(listener) } }
    }

    fun battery(ctx: Context): Pair<Int?, Boolean?> {
        val i: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (i == null) return null to null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else null
        return pct to (plugged != 0)
    }

    fun toJson(l: Location, battery: Int?): JSONObject = JSONObject().apply {
        put("lat", l.latitude)
        put("lon", l.longitude)
        if (l.hasAccuracy()) put("acc", l.accuracy.toDouble())
        if (l.hasAltitude()) put("alt", l.altitude)
        if (l.hasSpeed()) put("speed", l.speed.toDouble())
        if (l.hasBearing()) put("bearing", l.bearing.toDouble())
        put("provider", l.provider ?: "")
        put("time", l.time / 1000)
        if (battery != null) put("battery", battery)
    }
}
