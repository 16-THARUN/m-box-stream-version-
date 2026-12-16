package com.mbox.stream.util

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

object AudioOutputDetector {

    fun getActiveOutputDeviceName(context: Context): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "Phone Speaker"
        if (Build.VERSION.SDK_INT >= 23) {
            val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            for (dev in devices) {
                val type = dev.type
                val isBt = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        (Build.VERSION.SDK_INT >= 31 && type == 26) // TYPE_BLUETOOTH_LE
                if (isBt) {
                    val name = dev.productName?.toString()?.trim()
                    return if (!name.isNullOrBlank()) name else "Bluetooth Output"
                }
                if (type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                    val name = dev.productName?.toString()?.trim()
                    return if (!name.isNullOrBlank() && name != "Headphones") name else "Wired Headphones"
                }
                if (type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_ACCESSORY) {
                    val name = dev.productName?.toString()?.trim()
                    return if (!name.isNullOrBlank()) name else "USB Audio Device"
                }
            }
        }
        return "Phone Speaker"
    }
}
