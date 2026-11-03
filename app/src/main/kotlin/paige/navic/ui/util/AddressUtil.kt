/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.util

import androidx.core.net.toUri
import paige.navic.util.network.isLocalOrPrivate
import java.net.InetAddress

object AddressUtil {
	fun isAddressLocal(address: String): Boolean {
		return runCatching { InetAddress.getByName(address).isLocalOrPrivate() }.getOrDefault(false)
	}

	fun extractHostFromUri(uri: String): String? {
		return uri.toUri().host
	}
}
