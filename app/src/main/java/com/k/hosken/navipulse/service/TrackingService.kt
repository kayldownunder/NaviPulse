package com.k.hosken.navipulse.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.model.LatLng
import com.k.hosken.navipulse.MainActivity
import com.k.hosken.navipulse.data.AppDatabase
import com.k.hosken.navipulse.data.TripLog
import com.k.hosken.navipulse.data.encodeRoute
import com.k.hosken.navipulse.util.EventLog
import com.k.hosken.navipulse.util.GeocoderUtils
import com.k.hosken.navipulse.util.PermissionUtils
import com.k.hosken.navipulse.util.TripPromptNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TrackingService : Service() {

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private lateinit var db: AppDatabase

    private var timerJob: Job? = null
    private var startTime = 0L

    companion object {
        private const val CHANNEL_ID = "tracking_channel"
        private const val NOTIFICATION_ID = 1

        // GPS fixes worse than this are noise, not a real position.
        private const val MIN_ACCURACY_METERS = 20f

        // Segments shorter than this between consecutive fixes are typical GPS
        // jitter while stationary (parked, idling at lights), not real movement.
        private const val MIN_MOVEMENT_METERS = 5f

        // Speed readings below this are treated as "not underway" — 1.5 knots, the
        // conventional threshold below which a vessel's motion is dock drift/current
        // rather than real travel — and excluded from the moving-average speed calculation.
        private const val MIN_MOVING_SPEED_KMH = 2.778

        // No GPS position for this long gets a line in the trip log.
        private const val GPS_GAP_MS = 60_000L

        private val _isTracking = MutableStateFlow(false)
        val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

        private val _totalDistanceKm = MutableStateFlow(0.0)
        val totalDistanceKm: StateFlow<Double> = _totalDistanceKm.asStateFlow()

        private val _elapsedTimeMs = MutableStateFlow(0L)
        val elapsedTimeMs: StateFlow<Long> = _elapsedTimeMs.asStateFlow()

        private val _currentSpeedKmh = MutableStateFlow(0.0)
        val currentSpeedKmh: StateFlow<Double> = _currentSpeedKmh.asStateFlow()

        // Highest speed reading seen so far during the trip in progress.
        private val _currentTripMaxSpeedKmh = MutableStateFlow(0.0)
        val currentTripMaxSpeedKmh: StateFlow<Double> = _currentTripMaxSpeedKmh.asStateFlow()

        // Moving-average speed of the trip in progress, counting only time spent above
        // MIN_MOVING_SPEED_KMH (1.5 knots) — i.e. actually underway, not idling/drifting.
        private val _currentTripAvgSpeedKmh = MutableStateFlow(0.0)
        val currentTripAvgSpeedKmh: StateFlow<Double> = _currentTripAvgSpeedKmh.asStateFlow()

        // Wall-clock time the trip in progress has spent above MIN_MOVING_SPEED_KMH.
        private val _engineRunTimeMs = MutableStateFlow(0L)
        val engineRunTimeMs: StateFlow<Long> = _engineRunTimeMs.asStateFlow()

        private val _recordedPoints = MutableStateFlow<List<LatLng>>(emptyList())
        val recordedPoints: StateFlow<List<LatLng>> = _recordedPoints.asStateFlow()
    }

    // When the last GPS position arrived, to write long gaps into the trip log.
    private var lastFixAtMs = 0L

    // Time-weighted accumulators for the moving-average speed of the current trip.
    private var maxSpeedKmh = 0.0
    private var movingTimeMs = 0L
    private var movingSpeedTimeWeightedSum = 0.0
    private var lastSpeedSampleTimeMs = 0L

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        db = AppDatabase.getDatabase(this)
        createNotificationChannel()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { location ->
                    val now = System.currentTimeMillis()
                    if (lastFixAtMs != 0L && now - lastFixAtMs > GPS_GAP_MS) {
                        EventLog.add(this@TrackingService, "GPS gap: no position for ${(now - lastFixAtMs) / 1000} s")
                    }
                    lastFixAtMs = now
                    if (location.hasAccuracy() && location.accuracy > MIN_ACCURACY_METERS) {
                        return@let
                    }

                    recordSpeedSample(
                        speedKmh = if (location.hasSpeed()) location.speed * 3.6 else 0.0,
                        sampleTimeMs = location.time
                    )

                    val newPoint = LatLng(location.latitude, location.longitude)
                    val currentList = _recordedPoints.value
                    val lastPoint = currentList.lastOrNull()

                    if (lastPoint == null) {
                        _recordedPoints.value = currentList + newPoint
                        return@let
                    }

                    val results = FloatArray(1)
                    Location.distanceBetween(
                        lastPoint.latitude, lastPoint.longitude,
                        newPoint.latitude, newPoint.longitude,
                        results
                    )
                    val segmentMeters = results[0]

                    // Drop the fix entirely when it doesn't represent real movement,
                    // instead of letting stationary GPS jitter inflate the trip distance.
                    if (segmentMeters >= MIN_MOVEMENT_METERS) {
                        _totalDistanceKm.value += (segmentMeters / 1000.0)
                        _recordedPoints.value = currentList + newPoint
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "ACTION_START" -> {
                startTracking()
            }
            "ACTION_STOP" -> {
                EventLog.add(this, "Stop received")
                stopTrackingAndSave()
            }
            else -> {
                EventLog.recordAppExits(this)
                EventLog.add(
                    this,
                    "Android restarted the trip service by itself (saved trip: ${ActiveTripStore.hasTrip(this)})"
                )
                // No action: Android restarting the service after it closed NaviPulse
                // mid-trip (START_STICKY). Carry on with the saved trip, if there is one.
                if (ActiveTripStore.hasTrip(this)) startTracking() else if (!_isTracking.value) stopSelf()
            }
        }
        return START_STICKY
    }

    /** Folds one GPS speed reading into the current/max/moving-average trip stats. */
    private fun recordSpeedSample(speedKmh: Double, sampleTimeMs: Long) {
        _currentSpeedKmh.value = speedKmh
        if (speedKmh > maxSpeedKmh) {
            maxSpeedKmh = speedKmh
            _currentTripMaxSpeedKmh.value = maxSpeedKmh
        }

        if (lastSpeedSampleTimeMs != 0L) {
            val dt = sampleTimeMs - lastSpeedSampleTimeMs
            if (dt > 0 && speedKmh >= MIN_MOVING_SPEED_KMH) {
                movingTimeMs += dt
                movingSpeedTimeWeightedSum += speedKmh * dt
            }
        }
        lastSpeedSampleTimeMs = sampleTimeMs

        _engineRunTimeMs.value = movingTimeMs
        _currentTripAvgSpeedKmh.value = if (movingTimeMs > 0) movingSpeedTimeWeightedSum / movingTimeMs else 0.0
    }

    /**
     * Starts a new trip, or carries on with the one saved in [ActiveTripStore] when Android
     * closed NaviPulse mid-trip. A trip only ends when Stop is pressed and confirmed.
     */
    private fun startTracking() {
        if (_isTracking.value) return

        if (!PermissionUtils.hasLocationPermission(this)) {
            EventLog.add(this, "Can't start: location permission is off")
            stopSelf()
            return
        }

        // Android can still refuse (app closed and location only "While using the app", or
        // a background start not allowed). Uncaught, that refusal was every NaviPulse crash
        // from 17 Nov to 2 Dec 2026; now the trip just doesn't start and the user gets a
        // "tap to start" notification.
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                createNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
            )
        } catch (e: SecurityException) {
            abandonStart(e)
            return
        } catch (e: IllegalStateException) {
            abandonStart(e)
            return
        }
        TripPromptNotifier.cancel(this)

        val saved = ActiveTripStore.load(this)
        EventLog.add(
            this,
            if (saved == null) "Trip started (${EventLog.batteryState(this)})"
            else "Trip carried on after a gap: started ${(System.currentTimeMillis() - saved.startTime) / 60000} min ago, " +
                String.format(java.util.Locale.US, "%.2f km so far", saved.distanceKm)
        )
        lastFixAtMs = 0L
        _isTracking.value = true
        _totalDistanceKm.value = saved?.distanceKm ?: 0.0
        _currentSpeedKmh.value = 0.0
        _recordedPoints.value = saved?.points ?: emptyList()
        maxSpeedKmh = saved?.maxSpeedKmh ?: 0.0
        movingTimeMs = saved?.movingTimeMs ?: 0L
        movingSpeedTimeWeightedSum = saved?.movingSpeedTimeWeightedSum ?: 0.0
        // 0 = the first reading after a gap isn't counted as time underway.
        lastSpeedSampleTimeMs = 0L
        startTime = saved?.startTime ?: System.currentTimeMillis()
        _elapsedTimeMs.value = System.currentTimeMillis() - startTime
        _currentTripMaxSpeedKmh.value = maxSpeedKmh
        _engineRunTimeMs.value = movingTimeMs
        _currentTripAvgSpeedKmh.value = if (movingTimeMs > 0) movingSpeedTimeWeightedSum / movingTimeMs else 0.0
        saveActiveTrip()

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000)
            .setMinUpdateIntervalMillis(1500)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback,
                Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            EventLog.add(this, "GPS refused: ${e.message}")
        }

        timerJob = CoroutineScope(Dispatchers.Main).launch {
            var seconds = 0
            while (_isTracking.value) {
                _elapsedTimeMs.value = System.currentTimeMillis() - startTime
                if (++seconds % 5 == 0) saveActiveTrip()
                delay(1000)
            }
        }
    }

    private fun saveActiveTrip() {
        ActiveTripStore.save(
            this,
            ActiveTrip(
                startTime = startTime,
                distanceKm = _totalDistanceKm.value,
                maxSpeedKmh = maxSpeedKmh,
                movingTimeMs = movingTimeMs,
                movingSpeedTimeWeightedSum = movingSpeedTimeWeightedSum,
                points = _recordedPoints.value
            )
        )
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        EventLog.add(this, "App swiped away from recent apps (trip logging: ${_isTracking.value})")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Android is closing the service mid-trip: keep the latest position for when it resumes.
        if (_isTracking.value) {
            EventLog.add(this, "Trip service closed by Android mid-trip; trip saved to carry on")
            saveActiveTrip()
            fusedLocationClient.removeLocationUpdates(locationCallback)
            timerJob?.cancel()
            _isTracking.value = false
        }
        super.onDestroy()
    }

    /**
     * Android refused the foreground start (e.g. restarting by itself in the background).
     * Any saved trip stays saved; the notification opens NaviPulse, which carries it on.
     */
    private fun abandonStart(e: Exception) {
        EventLog.add(this, "Android refused to start logging: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
        TripPromptNotifier.show(this)
        stopSelf()
    }

    private fun stopTrackingAndSave() {
        if (!_isTracking.value) return

        fusedLocationClient.removeLocationUpdates(locationCallback)
        timerJob?.cancel()
        _isTracking.value = false

        val endLocation = recordedPoints.value.lastOrNull() ?: LatLng(0.0, 0.0)
        val startLocation = recordedPoints.value.firstOrNull() ?: LatLng(0.0, 0.0)
        val tripStartTime = startTime
        val tripEndTime = System.currentTimeMillis()
        val tripDistanceKm = totalDistanceKm.value
        val tripDurationMs = elapsedTimeMs.value
        // Average speed only over time the vessel was actually moving, not the whole trip duration.
        val tripAvgSpeedKmh = if (movingTimeMs > 0) movingSpeedTimeWeightedSum / movingTimeMs else 0.0
        val tripMaxSpeedKmh = maxSpeedKmh
        val tripMovingTimeMs = movingTimeMs
        val tripRoutePointsCsv = recordedPoints.value.encodeRoute()

        _currentSpeedKmh.value = 0.0
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Cleared now, not after the few seconds the street-name lookup below takes: pressing
        // Start (or reopening the app) in those seconds would otherwise pick this trip back up.
        ActiveTripStore.clear(this)

        // Geocoder.getFromLocation blocks on network I/O; run it (and the DB write)
        // off the main thread so stopping a trip can't trigger an ANR.
        CoroutineScope(Dispatchers.IO).launch {
            val startAddress = GeocoderUtils.getAddressFromLatLng(this@TrackingService, startLocation)
            val endAddress = GeocoderUtils.getAddressFromLatLng(this@TrackingService, endLocation)

            val trip = TripLog(
                startTimestamp = tripStartTime,
                endTimestamp = tripEndTime,
                distanceKm = tripDistanceKm,
                durationMs = tripDurationMs,
                avgSpeedKmh = tripAvgSpeedKmh,
                maxSpeedKmh = tripMaxSpeedKmh,
                movingTimeMs = tripMovingTimeMs,
                startAddress = startAddress,
                endAddress = endAddress,
                routePointsCsv = tripRoutePointsCsv
            )
            db.tripDao().insertTrip(trip)
            EventLog.add(
                this@TrackingService,
                String.format(java.util.Locale.US, "Trip saved: %.2f km, %d min", tripDistanceKm, tripDurationMs / 60000)
            )

            // A new trip may have started during the few seconds this took (8 Dec 2026 test:
            // Stop then Start straight away ended the new trip): only close down if not.
            withContext(Dispatchers.Main) {
                if (!_isTracking.value) stopSelf()
            }
        }
    }

    private fun createNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NaviPulse")
            .setContentText("Logging your trip. Tap to open; stop it in the app.")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Trip Tracking Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}