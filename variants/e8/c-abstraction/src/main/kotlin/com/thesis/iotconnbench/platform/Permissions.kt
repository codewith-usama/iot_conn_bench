package com.thesis.iotconnbench.platform

// E8 snapshot: lines 86-99 of android/app/src/main/kotlin/com/thesis/iotconnbench/platform/AndroidSupport.kt
// (object Permissions only; the rest of that file needs the app's BuildConfig and is not used by the slice).
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object Permissions {
    /** Runtime permissions needed for BLE on this API level (spec §5.1, §11). */
    fun bleRequired(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun missing(context: Context, perms: List<String>): List<String> =
        perms.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    fun bleGranted(context: Context) = missing(context, bleRequired()).isEmpty()
}
