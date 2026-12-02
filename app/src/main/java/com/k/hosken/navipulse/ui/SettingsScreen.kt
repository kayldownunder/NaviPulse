package com.k.hosken.navipulse.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness7
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.k.hosken.navipulse.R
import com.k.hosken.navipulse.util.PermissionUtils
import com.k.hosken.navipulse.util.timeZoneOptions

/** Served by GitHub Pages from index.html in the (public) NaviPulse repo. */
private const val PRIVACY_POLICY_URL = "https://kayldownunder.github.io/NaviPulse/"

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBackClicked: () -> Unit,
    onUnitsClicked: () -> Unit,
    onFontsClicked: () -> Unit,
    onBackupClicked: () -> Unit
) {
    val context = LocalContext.current
    val screenOnEnabled by viewModel.screenOnEnabled.collectAsState()
    val backgroundImagePath by viewModel.backgroundImagePath.collectAsState()
    val timeZoneId by viewModel.timeZoneId.collectAsState()

    var autoStartAllowed by remember {
        mutableStateOf(PermissionUtils.hasBackgroundLocationPermission(context))
    }
    // Re-check when coming back from Android's settings page.
    LifecycleResumeEffect(Unit) {
        autoStartAllowed = PermissionUtils.hasBackgroundLocationPermission(context)
        onPauseOrDispose {}
    }
    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        autoStartAllowed = granted
        if (!granted) {
            // Android 11+ often won't show the question again: send them to the page instead.
            Toast.makeText(
                context,
                "Set Location to \"Allow all the time\" to start trips by themselves",
                Toast.LENGTH_LONG
            ).show()
            openAppSettings(context)
        }
    }

    val backgroundPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.setBackgroundImage(uri) { success ->
                val message = if (success) "Dashboard background updated" else "Couldn't load that image"
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val customBackground = remember(backgroundImagePath) {
            backgroundImagePath?.let { path -> BitmapFactory.decodeFile(path)?.asImageBitmap() }
        }
        if (customBackground != null) {
            Image(
                bitmap = customBackground,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                painter = painterResource(R.drawable.dashboard_background_default),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(onClick = onBackClicked),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Text(
                    text = "Settings",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            SettingsSectionContainer {
                SettingsRow(
                    icon = Icons.Default.Straighten,
                    label = "Units",
                    onClick = onUnitsClicked
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                SettingsRow(
                    icon = Icons.Default.TextFields,
                    label = "Fonts",
                    onClick = onFontsClicked
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                TimeRegionRow(
                    selectedZoneId = timeZoneId,
                    onZoneSelected = viewModel::setTimeZoneId
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                SettingsRow(
                    icon = Icons.Default.Wallpaper,
                    label = "Dashboard Background",
                    onClick = {
                        backgroundPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val thumbnail = remember(backgroundImagePath) {
                                backgroundImagePath?.let { path ->
                                    BitmapFactory.decodeFile(path)?.asImageBitmap()
                                }
                            }
                            if (thumbnail != null) {
                                Image(
                                    bitmap = thumbnail,
                                    contentDescription = "Current background",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            viewModel.resetBackgroundImage()
                                            Toast.makeText(
                                                context,
                                                "Background reset to default",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        .padding(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestartAlt,
                                        contentDescription = "Reset to default",
                                        tint = Color.White
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                SettingsRow(
                    icon = Icons.Default.Brightness7,
                    label = "Screen On",
                    trailing = {
                        Switch(
                            checked = screenOnEnabled,
                            onCheckedChange = viewModel::setScreenOnEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color.White.copy(alpha = 0.4f),
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.2f)
                            )
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                // Starting a trip by itself when the car's Bluetooth connects needs location
                // "Allow all the time"; without it Android refuses (it used to crash the app).
                SettingsRow(
                    icon = Icons.Default.Bluetooth,
                    label = "Auto-start trips (Bluetooth)",
                    onClick = {
                        if (!autoStartAllowed && PermissionUtils.hasLocationPermission(context) &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ) {
                            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            openAppSettings(context)
                        }
                    },
                    trailing = {
                        Text(
                            text = if (autoStartAllowed) "On" else "Off",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 14.sp
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                SettingsRow(
                    icon = Icons.Default.CloudSync,
                    label = "Backup",
                    onClick = onBackupClicked
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionContainer {
                SettingsRow(
                    icon = Icons.Default.Info,
                    label = "About",
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
                        context.startActivity(intent)
                    }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

/** NaviPulse's page in Android settings (Permissions > Location lives there). */
private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

@Composable
internal fun SettingsSectionContainer(
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.55f))
    ) {
        content()
    }
}

@Composable
private fun TimeRegionRow(
    selectedZoneId: String,
    onZoneSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = remember(selectedZoneId) {
        timeZoneOptions.firstOrNull { it.id == selectedZoneId }?.label ?: selectedZoneId
    }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Public,
                contentDescription = null,
                tint = Color.White
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Time Region",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = selectedLabel,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = Color.White
            )
        }

        if (expanded) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                items(timeZoneOptions) { option ->
                    val isSelected = option.id == selectedZoneId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) Color.White.copy(alpha = 0.25f) else Color.Transparent
                            )
                            .clickable {
                                onZoneSelected(option.id)
                                expanded = false
                            }
                            .padding(vertical = 12.dp, horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = option.label,
                            color = Color.White,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Text(text = "✓", color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun SettingsRow(
    icon: ImageVector,
    label: String,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        when {
            trailing != null -> trailing()
            onClick != null -> Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}
