package com.k.hosken.navipulse.service

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import com.k.hosken.navipulse.data.decodeRoute
import com.k.hosken.navipulse.data.encodeRoute

/**
 * The trip in progress, written to disk every few seconds. If Android closes NaviPulse
 * mid-trip, the trip carries on from here when the service restarts or the app is opened
 * again, and only ends when Stop is pressed and confirmed. Before this (8 Dec 2026) the trip
 * lived only in memory, so a closed app lost or cut short the whole boat trip.
 */
data class ActiveTrip(
    val startTime: Long,
    val distanceKm: Double,
    val maxSpeedKmh: Double,
    val movingTimeMs: Long,
    val movingSpeedTimeWeightedSum: Double,
    val points: List<LatLng>
)

object ActiveTripStore {
    private const val PREFS = "active_trip"
    private const val KEY_START = "start_time"
    private const val KEY_DISTANCE = "distance_km"
    private const val KEY_MAX_SPEED = "max_speed_kmh"
    private const val KEY_MOVING_TIME = "moving_time_ms"
    private const val KEY_MOVING_SUM = "moving_speed_sum"
    private const val KEY_POINTS = "points"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasTrip(context: Context): Boolean = prefs(context).getLong(KEY_START, 0L) > 0L

    fun load(context: Context): ActiveTrip? {
        val p = prefs(context)
        val start = p.getLong(KEY_START, 0L)
        if (start <= 0L) return null
        return ActiveTrip(
            startTime = start,
            distanceKm = Double.fromBits(p.getLong(KEY_DISTANCE, 0.0.toBits())),
            maxSpeedKmh = Double.fromBits(p.getLong(KEY_MAX_SPEED, 0.0.toBits())),
            movingTimeMs = p.getLong(KEY_MOVING_TIME, 0L),
            movingSpeedTimeWeightedSum = Double.fromBits(p.getLong(KEY_MOVING_SUM, 0.0.toBits())),
            points = p.getString(KEY_POINTS, "").orEmpty().decodeRoute()
        )
    }

    fun save(context: Context, trip: ActiveTrip) {
        prefs(context).edit()
            .putLong(KEY_START, trip.startTime)
            .putLong(KEY_DISTANCE, trip.distanceKm.toBits())
            .putLong(KEY_MAX_SPEED, trip.maxSpeedKmh.toBits())
            .putLong(KEY_MOVING_TIME, trip.movingTimeMs)
            .putLong(KEY_MOVING_SUM, trip.movingSpeedTimeWeightedSum.toBits())
            .putString(KEY_POINTS, trip.points.encodeRoute())
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
    }
}
