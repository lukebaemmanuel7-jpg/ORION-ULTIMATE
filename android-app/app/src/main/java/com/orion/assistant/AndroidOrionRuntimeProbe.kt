package com.orion.assistant

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import com.orion.assistant.core.OrionRuntimeProfile

/** Reads a fresh, best-effort device profile. No measurements are fabricated. */
class AndroidOrionRuntimeProbe(context: Context) {
    private val appContext = context.applicationContext

    fun snapshot(): OrionRuntimeProfile? = runCatching {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val totalRam = if (Build.VERSION.SDK_INT >= 16) memory.totalMem else 0L
        val storage = StatFs(appContext.filesDir.absolutePath)
        val availableStorage = storage.availableBytes
        val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = if (Build.VERSION.SDK_INT >= 23) {
            val active = connectivity.activeNetwork
            active != null && connectivity.getNetworkCapabilities(active)?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            ) == true
        } else {
            @Suppress("DEPRECATION")
            connectivity.activeNetworkInfo?.isConnected == true
        }
        val batteryIntent: Intent? = appContext.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPercent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            power.currentThermalStatus
        } else null

        OrionRuntimeProfile(
            totalRamBytes = totalRam,
            availableRamBytes = memory.availMem,
            availableStorageBytes = availableStorage,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            supportedAbis = Build.SUPPORTED_ABIS.toSet(),
            batteryPercent = batteryPercent,
            thermalStatus = thermal,
            networkAvailable = network
        )
    }.getOrNull()
}
