package dev.opencode.mobile.ui.common

import android.content.Context
import android.content.res.Configuration
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** A real keyboard (tablet keyboard case, USB, Bluetooth) rather than the soft IME. */
fun hasPhysicalKeyboard(context: Context): Boolean {
    if (context.resources.configuration.keyboard != Configuration.KEYBOARD_NOKEYS) return true
    val manager = context.getSystemService(InputManager::class.java) ?: return false
    return manager.inputDeviceIds.any { id ->
        val device = manager.getInputDevice(id) ?: return@any false
        val physical = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) !device.isVirtual else device.id >= 0
        physical && (device.sources and InputDevice.SOURCE_KEYBOARD) != 0 &&
            device.keyboardType != InputDevice.KEYBOARD_TYPE_NONE
    }
}

/**
 * Tracks a physical keyboard, including Bluetooth/USB keyboards that connect after the screen was
 * composed (the InputManager listener fires for add/remove). Used to focus the terminal without
 * pulling up the soft keyboard.
 */
@Composable
fun rememberPhysicalKeyboard(): Boolean {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var attached by remember { mutableStateOf(hasPhysicalKeyboard(context)) }
    DisposableEffect(context) {
        val manager = context.getSystemService(InputManager::class.java)
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                attached = hasPhysicalKeyboard(context)
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                attached = hasPhysicalKeyboard(context)
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                attached = hasPhysicalKeyboard(context)
            }
        }
        manager?.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        onDispose { manager?.unregisterInputDeviceListener(listener) }
    }
    return attached || configuration.keyboard != Configuration.KEYBOARD_NOKEYS
}
