package com.xrayclient.app.util

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Компонент для обработки разрешений Android.
 * [[PermissionHandler]] — обёртка над ActivityResultContracts.RequestMultiplePermissions.
 */
@Composable
fun rememberPermissionHandler(permissions: Array<String>): PermissionState {
    val context = LocalContext.current
    
    val permissionState = remember { 
        PermissionState(permissions)
    }

    LaunchedEffect(Unit) {
        val allGranted = permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (!allGranted) {
            permissionState.requestPermissions()
        }
    }

    return permissionState
}

class PermissionState(
    private val permissions: Array<String>
) {
    var isPermissionGranted by mutableStateOf(false)
        private set

    var permissionDenied by mutableStateOf(false)
        private set

    private lateinit var launcher: ActivityResultLauncher<Array<String>>

    fun initLauncher(activity: androidx.activity.ComponentActivity) {
        launcher = activity.registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissionsResult ->
            val allGranted = permissionsResult.values.all { it }
            onPermissionsResult(permissionsResult, allGranted)
        }
    }

    fun onPermissionsResult(result: Map<String, Boolean>, allGranted: Boolean) {
        isPermissionGranted = allGranted
        permissionDenied = !allGranted
    }

    fun requestPermissions() {
        if (::launcher.isInitialized) {
            launcher.launch(permissions)
        }
    }

    @Composable
    fun hasPermission(permission: String): Boolean {
        val context = LocalContext.current
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
