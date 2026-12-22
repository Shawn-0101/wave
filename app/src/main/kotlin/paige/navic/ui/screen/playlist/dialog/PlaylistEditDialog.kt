/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.playlist.dialog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.repository.CollectionRepository
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.component.common.SegmentedListButton
import paige.navic.ui.component.common.SegmentedListButtonDefaults
import paige.navic.ui.component.dialog.FormDialog
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.outlined.Edit
import paige.navic.util.Logger
import java.io.ByteArrayOutputStream

private const val MAX_IMAGE_SIZE = 1500

internal fun sampleSizeFor(width: Int, height: Int, maxSize: Int): Int {
	var sampleSize = 1
	while (maxOf(width, height) / sampleSize > maxSize) sampleSize *= 2
	return sampleSize
}

/** What makes an image with this EXIF orientation upright: mirror it left to right if true, then turn it clockwise. */
internal fun uprightTransform(orientation: Int): Pair<Int, Boolean> = when (orientation) {
	ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
	ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
	ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
	ExifInterface.ORIENTATION_TRANSPOSE -> 270 to true
	ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
	ExifInterface.ORIENTATION_TRANSVERSE -> 90 to true
	ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
	else -> 0 to false
}

/** Phone photos can exceed the server's upload limit, so send a smaller JPEG. */
private fun readAsJpeg(context: Context, uri: Uri): ByteArray {
	val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
	context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
	val options = BitmapFactory.Options().apply {
		inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_IMAGE_SIZE)
	}
	val decoded = context.contentResolver.openInputStream(uri).use {
		BitmapFactory.decodeStream(it, null, options)
	} ?: error("Could not read the selected image")
	// BitmapFactory ignores EXIF, so camera portraits would upload sideways
	val orientation = context.contentResolver.openInputStream(uri)?.use {
		ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
	} ?: ExifInterface.ORIENTATION_NORMAL
	val (degrees, mirrored) = uprightTransform(orientation)
	val bitmap = if (degrees == 0 && !mirrored) decoded else Bitmap.createBitmap(
		decoded, 0, 0, decoded.width, decoded.height,
		Matrix().apply {
			if (mirrored) postScale(-1f, 1f)
			postRotate(degrees.toFloat())
		},
		true
	).also { if (it !== decoded) decoded.recycle() }
	return ByteArrayOutputStream().use { output ->
		bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
		bitmap.recycle()
		output.toByteArray()
	}
}

@Composable
fun PlaylistEditDialog(
	playlist: DomainPlaylist,
	onDismissRequest: () -> Unit,
	onSaved: () -> Unit
) {
	val repository = koinInject<CollectionRepository>()
	val imageLoader = koinInject<ImageLoader>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var name by rememberSaveable { mutableStateOf(playlist.name.orEmpty()) }
	var image by rememberSaveable { mutableStateOf<Uri?>(null) }
	var saving by remember { mutableStateOf(false) }
	var failed by remember { mutableStateOf(false) }
	val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
		if (uri != null) image = uri
	}

	val save: () -> Unit = {
		saving = true
		failed = false
		scope.launch {
			var changed = false
			try {
				val newName = name.trim()
				if (newName != playlist.name) {
					repository.renamePlaylist(playlist.id, newName)
					changed = true
				}
				image?.let { uri ->
					val jpeg = withContext(Dispatchers.IO) { readAsJpeg(context, uri) }
					repository.setPlaylistImage(playlist.id, jpeg)
					changed = true
				}
				onDismissRequest()
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Logger.e("PlaylistEditDialog", "Failed to update playlist", e)
				failed = true
			} finally {
				saving = false
				// refresh even if only the rename got through before the photo failed
				if (changed) onSaved()
			}
		}
	}

	FormDialog(
		onDismissRequest = onDismissRequest,
		icon = { Icon(Icons.Outlined.Edit, null) },
		title = { Text(stringResource(R.string.title_edit_playlist)) },
		buttons = {
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = save,
				enabled = !saving && name.isNotBlank(),
				shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2),
				colors = SegmentedListButtonDefaults.primaryColors()
			) {
				if (saving) CircularProgressIndicator(Modifier.size(20.dp))
				Text(stringResource(R.string.action_save))
			}
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = onDismissRequest,
				enabled = !saving,
				shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
			) {
				Text(stringResource(R.string.action_cancel))
			}
		},
		content = {
			val selected = image
			if (selected != null) {
				AsyncImage(
					model = selected,
					imageLoader = imageLoader,
					contentDescription = stringResource(R.string.info_playlist_photo),
					contentScale = ContentScale.Crop,
					modifier = Modifier
						.size(120.dp)
						.clip(MaterialTheme.shapes.medium)
				)
			} else {
				CoverArt(
					modifier = Modifier.size(120.dp),
					coverArtId = playlist.coverArtId,
					contentDescription = stringResource(R.string.info_playlist_photo)
				)
			}
			OutlinedButton(
				onClick = {
					picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
				},
				enabled = !saving
			) {
				Text(stringResource(R.string.action_change_photo))
			}
			TextField(
				value = name,
				onValueChange = { name = it },
				label = { Text(stringResource(R.string.option_playlist_name)) },
				singleLine = true
			)
			if (failed) Text(stringResource(R.string.notice_playlist_update_failed))
		}
	)
}
