/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.util

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import coil3.ImageLoader
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import paige.navic.domain.manager.runtime.StorageManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.util.Logger
import java.util.concurrent.Executors

/**
 * Small util for attempting to load cached artworks from Coil first,
 * before resorting to doing the normal behavior of ExoPlayer (which just fetches the provided image url)
 */
@OptIn(UnstableApi::class)
class ExoArtworkLoader(
	context: Context,
	dataSourceFactory: DataSource.Factory,
	private val imageLoader: ImageLoader,
	private val sessionManager: SessionManager,
	private val storageManager: StorageManager,
): BitmapLoader {
	private val bitmapLoader = DataSourceBitmapLoader.Builder(context)
		.setDataSourceFactory(dataSourceFactory)
		// Notification and lock-screen art never needs more; a 4096 px cover wastes ~64 MB.
		.setMaximumOutputDimension(1024)
		.build()

	/** Cover files are read off the session's main thread. */
	private val diskExecutor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

	override fun supportsMimeType(mimeType: String): Boolean {
		return bitmapLoader.supportsMimeType(mimeType)
	}

	override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
		return bitmapLoader.decodeBitmap(data)
	}

	override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
		val coverId = uri.lastPathSegment ?: return Futures.immediateFuture(null)
		val cached = diskExecutor.submit<ByteArray?> { readCachedArtwork(coverId) }
		return Futures.transformAsync(cached, { bytes ->
			if (bytes != null) decodeBitmap(bytes)
			else bitmapLoader.loadBitmap(sessionManager.getCoverArtUrl(coverId).toUri())
		}, MoreExecutors.directExecutor())
	}

	private fun readCachedArtwork(coverId: String): ByteArray? = try {
		storageManager.getCoverArtFile(coverId)?.readBytes() ?: run {
			val diskCache = imageLoader.diskCache
			val snapshot = diskCache?.openSnapshot(coverId)
				?: listOf("1024", "4096").firstNotNullOfOrNull { size ->
					diskCache?.openSnapshot("$coverId#size=$size")
				}
			snapshot.use { it?.data?.toFile()?.readBytes() }
		}
	} catch (e: Exception) {
		Logger.w("BitmapLoader", "could not read artwork data", e)
		null
	}
}
