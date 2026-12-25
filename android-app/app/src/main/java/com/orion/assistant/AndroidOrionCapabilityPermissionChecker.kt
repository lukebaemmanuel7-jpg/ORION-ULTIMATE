package com.orion.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.orion.assistant.core.OrionCapabilityPermission
import com.orion.assistant.core.OrionCapabilityPermissionChecker

/**
 * Android permission adapter. Sensitive grants are never inferred from a
 * registry declaration; the OS permission state is checked at call time.
 * SAF file access and external-account consent remain denied until a
 * dedicated, persisted user grant adapter is connected.
 */
class AndroidOrionCapabilityPermissionChecker(
    context: Context
) : OrionCapabilityPermissionChecker {
    private val appContext = context.applicationContext

    override fun isGranted(permission: OrionCapabilityPermission): Boolean = when (permission) {
        OrionCapabilityPermission.READ_MEMORY,
        OrionCapabilityPermission.WRITE_MEMORY -> true // private app-owned ORION DATA only

        OrionCapabilityPermission.NETWORK -> {
            val internetDeclared = appContext.checkCallingOrSelfPermission(
                Manifest.permission.INTERNET
            ) == PackageManager.PERMISSION_GRANTED
            val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val active = if (Build.VERSION.SDK_INT >= 23) manager?.activeNetwork else null
            val online = if (Build.VERSION.SDK_INT >= 23 && active != null) {
                manager?.getNetworkCapabilities(active)?.let { capabilities ->
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                } == true
            } else false
            internetDeclared && online
        }

        OrionCapabilityPermission.MICROPHONE ->
            appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        OrionCapabilityPermission.CAMERA ->
            appContext.checkSelfPermission(Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED

        // Only navigation among ORION-owned screens is granted here.
        OrionCapabilityPermission.ORION_NAVIGATION -> true

        OrionCapabilityPermission.ACCESSIBILITY_CONTROL ->
            OrionAccessibilityService.isEnabled(appContext) && OrionAccessibilityService.isConnected()

        OrionCapabilityPermission.APP_LAUNCH -> true

        OrionCapabilityPermission.DEVICE_ACTION,
        OrionCapabilityPermission.READ_FILES,
        OrionCapabilityPermission.WRITE_FILES,
        OrionCapabilityPermission.EXTERNAL_ACCOUNT -> false
    }
}
