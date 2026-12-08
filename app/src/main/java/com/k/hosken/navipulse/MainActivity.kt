package com.k.hosken.navipulse

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.k.hosken.navipulse.ui.BackupScreen
import com.k.hosken.navipulse.ui.DashboardScreen
import com.k.hosken.navipulse.ui.DashboardViewModel
import com.k.hosken.navipulse.ui.ExportScreen
import com.k.hosken.navipulse.ui.FontsScreen
import com.k.hosken.navipulse.ui.SettingsScreen
import com.k.hosken.navipulse.ui.SettingsViewModel
import com.k.hosken.navipulse.ui.TripDetailScreen
import com.k.hosken.navipulse.ui.UnitsScreen
import com.k.hosken.navipulse.ui.theme.NaviPulseTheme
import com.k.hosken.navipulse.ui.theme.toColor
import com.k.hosken.navipulse.ui.theme.toFontFamily
import com.k.hosken.navipulse.ui.theme.toScale
import com.k.hosken.navipulse.service.ActiveTripStore
import com.k.hosken.navipulse.service.TrackingService
import com.k.hosken.navipulse.util.EventLog
import com.k.hosken.navipulse.util.PermissionUtils
import com.k.hosken.navipulse.util.TripPromptNotifier

private sealed class Screen {
    data object Dashboard : Screen()
    data class TripDetail(val tripId: Long) : Screen()
    data object Settings : Screen()
    data object Units : Screen()
    data object Fonts : Screen()
    data object Export : Screen()
    data object Backup : Screen()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            EventLog.recordAppExits(this)
            EventLog.add(this, "App opened")
        }
        if (savedInstanceState == null) startTripIfAsked(intent)
        setContent {
            val settingsViewModel: SettingsViewModel = viewModel()
            val appFont by settingsViewModel.appFont.collectAsState()
            val textColor by settingsViewModel.textColor.collectAsState()
            val textSize by settingsViewModel.textSize.collectAsState()
            NaviPulseTheme(
                fontFamily = appFont.toFontFamily(),
                textColor = textColor.toColor(),
                textSizeScale = textSize.toScale()
            ) {
                val dashboardViewModel: DashboardViewModel = viewModel()
                var screen by remember { mutableStateOf<Screen>(Screen.Dashboard) }

                val screenOnEnabled by settingsViewModel.screenOnEnabled.collectAsState()
                DisposableEffect(screenOnEnabled) {
                    if (screenOnEnabled) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose {}
                }

                when (val currentScreen = screen) {
                    is Screen.Dashboard -> DashboardScreen(
                        viewModel = dashboardViewModel,
                        onTripClicked = { tripId -> screen = Screen.TripDetail(tripId) },
                        onSettingsClicked = { screen = Screen.Settings },
                        onExportClicked = { screen = Screen.Export }
                    )

                    is Screen.Export -> ExportScreen(
                        viewModel = dashboardViewModel,
                        onBackClicked = { screen = Screen.Dashboard }
                    )

                    is Screen.TripDetail -> TripDetailScreen(
                        tripId = currentScreen.tripId,
                        viewModel = dashboardViewModel,
                        onBackClicked = { screen = Screen.Dashboard }
                    )

                    is Screen.Settings -> SettingsScreen(
                        viewModel = settingsViewModel,
                        onBackClicked = { screen = Screen.Dashboard },
                        onUnitsClicked = { screen = Screen.Units },
                        onFontsClicked = { screen = Screen.Fonts },
                        onBackupClicked = { screen = Screen.Backup }
                    )

                    is Screen.Units -> UnitsScreen(
                        viewModel = settingsViewModel,
                        onBackClicked = { screen = Screen.Settings }
                    )

                    is Screen.Fonts -> FontsScreen(
                        viewModel = settingsViewModel,
                        onBackClicked = { screen = Screen.Settings }
                    )

                    is Screen.Backup -> BackupScreen(
                        viewModel = settingsViewModel,
                        onBackClicked = { screen = Screen.Settings }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeOpenTrip()
    }

    /**
     * A trip that was still going when Android closed NaviPulse carries on as soon as the app
     * is opened again (8 Dec 2026: trips used to end by themselves); only Stop ends it.
     */
    private fun resumeOpenTrip() {
        if (TrackingService.isTracking.value || !ActiveTripStore.hasTrip(this) ||
            !PermissionUtils.hasLocationPermission(this)
        ) return
        TripPromptNotifier.cancel(this)
        EventLog.add(this, "App opened with a trip still open: carrying it on")
        startService(Intent(this, TrackingService::class.java).apply { action = "ACTION_START" })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startTripIfAsked(intent)
    }

    /**
     * The "trip paused - tap to keep logging" notification opens the app with this extra.
     * NaviPulse is on screen now, so Android allows the location service to start.
     */
    private fun startTripIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(TripPromptNotifier.EXTRA_START_TRIP, false) != true) return
        intent.removeExtra(TripPromptNotifier.EXTRA_START_TRIP)
        TripPromptNotifier.cancel(this)
        if (TrackingService.isTracking.value || !PermissionUtils.hasLocationPermission(this)) return
        startService(Intent(this, TrackingService::class.java).apply { action = "ACTION_START" })
    }
}
