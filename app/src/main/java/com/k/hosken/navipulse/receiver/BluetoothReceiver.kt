package com.k.hosken.navipulse.receiver

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.k.hosken.navipulse.service.TrackingService
import com.k.hosken.navipulse.util.PermissionUtils
import com.k.hosken.navipulse.util.TripPromptNotifier

class BluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                // Auto-start when the connected device looks like a car head unit. The app is
                // closed here, so Android only allows the location service to start if location
                // is "Allow all the time". With "While using the app" it threw a
                // SecurityException and crashed every time the car connected (49 crashes,
                // 17 Nov to 2 Dec 2026): ask with a "tap to start" notification instead.
                if (!PermissionUtils.hasLocationPermission(context) || !isCarAudioDevice(context, intent)) {
                    return
                }
                if (!PermissionUtils.hasBackgroundLocationPermission(context)) {
                    TripPromptNotifier.show(context)
                    return
                }
                val startIntent = Intent(context, TrackingService::class.java).apply {
                    action = "ACTION_START"
                }
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(startIntent)
                    } else {
                        context.startService(startIntent)
                    }
                } catch (e: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException (Android 12+) is one of these.
                    TripPromptNotifier.show(context)
                } catch (e: SecurityException) {
                    TripPromptNotifier.show(context)
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                // Only stop for the car head unit disconnecting - otherwise an unrelated
                // accessory (earbuds, a watch) dropping mid-trip would cut tracking short.
                if (isCarAudioDevice(context, intent)) {
                    val stopIntent = Intent(context, TrackingService::class.java).apply {
                        action = "ACTION_STOP"
                    }
                    context.startService(stopIntent)
                }
            }
        }
    }

    /**
     * Restricts auto-start to actual car head units (car audio / hands-free profile),
     * so connecting headphones, a watch, or any other accessory at home doesn't log a
     * bogus trip.
     */
    private fun isCarAudioDevice(context: Context, intent: Intent): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

        val deviceClass = device?.bluetoothClass?.deviceClass
        return deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
            deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
    }
}
