package com.orion.assistant.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock

/** Inventaire local en lecture seule. Aucun identifiant matériel sensible n'est collecté. */
object AndroidCapabilityProfiler {
    private const val CACHE_MS = 10_000L
    private val lock = Any()
    @Volatile private var cachedAt = 0L
    @Volatile private var cached: RuntimeCapabilityProfile? = null
    private val gpuRenderer: String? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { detectGpuRenderer() }

    fun collect(context: Context, forceRefresh: Boolean = false): RuntimeCapabilityProfile {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            val previous = cached
            if (!forceRefresh && previous != null && now - cachedAt < CACHE_MS) return previous

            val activity = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo()
            activity.getMemoryInfo(memory)
            val stat = StatFs(app.filesDir.absolutePath)
            val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager

            val batteryIntent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val battery = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
            val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = if (status < 0) null else status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

            val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { power.currentThermalStatus }.getOrDefault(-1)
            } else -1
            val thermalLabel = when (thermal) {
                0 -> "NORMAL"; 1 -> "LÉGER"; 2 -> "MODÉRÉ"; 3 -> "SÉVÈRE"
                4 -> "CRITIQUE"; 5 -> "URGENT"; 6 -> "ARRÊT"; else -> "NON DISPONIBLE"
            }

            val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
            val transport = when {
                network == null -> "HORS LIGNE"
                network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
                network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "MOBILE"
                network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                network.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "BLUETOOTH"
                else -> "CONNECTÉ"
            }

            val result = RuntimeCapabilityProfile(
                platform = "Android",
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                cpuArchitecture = Build.SUPPORTED_ABIS.firstOrNull() ?: System.getProperty("os.arch").orEmpty(),
                cpuModel = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE,
                logicalProcessors = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
                totalRamBytes = memory.totalMem,
                availableRamBytes = memory.availMem,
                lowMemory = memory.lowMemory || activity.isLowRamDevice,
                totalStorageBytes = stat.totalBytes,
                freeStorageBytes = stat.availableBytes,
                gpuRenderer = gpuRenderer,
                npuStatus = "Non exposé par une API Android universelle",
                batteryPercent = battery,
                charging = charging,
                thermalStatus = thermalLabel,
                thermalSeverity = thermal,
                powerSaveMode = power.isPowerSaveMode,
                networkTransport = transport
            )
            cached = result
            cachedAt = now
            return result
        }
    }

    /**
     * Détection informative via EGL. Le runtime llama.cpp livré par ce projet est
     * actuellement compilé CPU-only : ce résultat ne promet aucune accélération GPU.
     */
    private fun detectGpuRenderer(): String? {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        var initialized = false
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return null
            val versions = IntArray(2)
            if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) return null
            initialized = true

            val configAttributes = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, configs.size, count, 0) ||
                count[0] < 1
            ) return null
            val config = configs[0] ?: return null

            val contextAttributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return null

            val surfaceAttributes = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttributes, 0)
            if (surface == EGL14.EGL_NO_SURFACE) return null
            if (!EGL14.eglMakeCurrent(display, surface, surface, eglContext)) return null
            return GLES20.glGetString(GLES20.GL_RENDERER)?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            return null
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
                if (surface != EGL14.EGL_NO_SURFACE) runCatching { EGL14.eglDestroySurface(display, surface) }
                if (eglContext != EGL14.EGL_NO_CONTEXT) runCatching { EGL14.eglDestroyContext(display, eglContext) }
                if (initialized) runCatching { EGL14.eglTerminate(display) }
            }
        }
    }
}

/** Adaptateur injecté du profil commun pour le CORE partagé. */
class AndroidCapabilityProfileProvider(private val context: Context) : CapabilityProfileProvider {
    override fun collect(): RuntimeCapabilityProfile = AndroidCapabilityProfiler.collect(context)
}
