package com.supernova.launcher.data

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

// One audio-output snapshot shared by the foreground monitor and background
// wakeups, so wired, classic Bluetooth and BLE audio are classified the same
// way in both paths.
object AudioOutputs {

    fun current(context: Context): List<AudioOutput> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return emptyList()
        val devices = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
            .getOrDefault(emptyArray())
        return devices.mapNotNull { device ->
            val kind = kindFor(device.type) ?: return@mapNotNull null
            AudioOutput(kind, device.address.orEmpty(), device.productName?.toString().orEmpty())
        }
    }

    internal fun kindFor(type: Int): OutputKind? = when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET -> OutputKind.WIRED
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputKind.BLUETOOTH
        else -> if (isBleAudio(type)) OutputKind.BLUETOOTH else null
    }

    private fun isBleAudio(type: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
}
