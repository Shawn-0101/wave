/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.runtime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.suspendCancellableCoroutine
import paige.navic.di.ActivityProvider
import java.util.UUID
import kotlin.coroutines.resume

class PermissionManager(
	private val context: Context,
	private val activities: ActivityProvider
) {
	/** Registers against the activity alive at call time, so a recreated activity still gets the result. */
	private suspend fun request(permission: String): Boolean =
		suspendCancellableCoroutine { continuation ->
			val registry = activities.get<ComponentActivity>().activityResultRegistry
			lateinit var launcher: ActivityResultLauncher<String>
			launcher = registry.register(
				UUID.randomUUID().toString(),
				ActivityResultContracts.RequestPermission()
			) { isGranted ->
				launcher.unregister()
				if (continuation.isActive) continuation.resume(isGranted)
			}
			continuation.invokeOnCancellation { launcher.unregister() }
			launcher.launch(permission)
		}

	fun openPermissionsSettings() {
		val activity = activities.get<ComponentActivity>()
		val intent = Intent(ACTION_APPLICATION_DETAILS_SETTINGS)
		intent.data = Uri.fromParts("package", activity.packageName, null)
		intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
		activity.startActivity(intent)
	}

	suspend fun requestLocalNetworkPermission(): Boolean {
		if (Build.VERSION.SDK_INT < 37) {
			// this permission is only needed on android 17
			return true
		}

		val alreadyGranted = context.checkSelfPermission(
			Manifest.permission.ACCESS_LOCAL_NETWORK
		) == PackageManager.PERMISSION_GRANTED

		return alreadyGranted || request(Manifest.permission.ACCESS_LOCAL_NETWORK)
	}

	suspend fun requestNotificationsPermission(): Boolean {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
			return true
		}

		val alreadyGranted = context.checkSelfPermission(
			Manifest.permission.POST_NOTIFICATIONS
		) == PackageManager.PERMISSION_GRANTED

		return alreadyGranted || request(Manifest.permission.POST_NOTIFICATIONS)
	}
}
