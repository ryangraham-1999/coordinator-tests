package com.streamlinemyjob.inspect.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.photo.CameraSource
import com.streamlinemyjob.inspect.photo.CaptureFailed
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The camera screen's state (designs/stage-2-camera.md 4.7): how many photos the finding has, the newest one small, the low-space
 * warning, "Saving..." while a shot is encoded and written, and the text of any refusal.
 */
class CameraViewModel(private val container: AppContainer, private val findingId: String) : ViewModel() {
    var count by mutableIntStateOf(0)
        private set
    var last by mutableStateOf<Bitmap?>(null)
        private set
    var lowSpace by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The camera could not start (its message), shown in `error`. */
    fun cameraError(text: String) {
        error = text
    }

    /** Reads the finding's photos and the free space. */
    fun refresh() {
        viewModelScope.launch {
            val (n, newest, low) = io {
                val photos = container.repository().photosForFinding(findingId)
                val small = photos.lastOrNull()?.let { decodeSmall(it.relPath) }
                Triple(photos.size, small, safeFree() < Photos.LOW_SPACE_BYTES)
            }
            count = n
            last = newest
            lowSpace = low
        }
    }

    private fun safeFree(): Long = try {
        container.freeBytes()
    } catch (e: Exception) {
        Long.MAX_VALUE // a folder that cannot be asked gives no warning; the write itself will say if it fails
    }

    private fun decodeSmall(relPath: String): Bitmap? = try {
        PhotoThumbnails.decode(container, relPath, 160)
    } catch (e: Exception) {
        null
    }

    /**
     * The shutter (4.7): take a picture into memory, then off the main thread rotate, scale, stamp and compress it (4.3, 4.13) and add it
     * with `addPhoto`. Any failure shows its text and saves nothing. The shutter is not blocked for low space (C11).
     */
    fun shoot(source: CameraSource) {
        if (saving) return
        if (count >= Photos.MAX_PER_FINDING) {
            error = Messages.PHOTO_LIMIT
            return
        }
        saving = true
        error = null
        viewModelScope.launch {
            val refusal: Refused? = try {
                val shot = source.takeShot()
                withContext(Dispatchers.Default) {
                    try {
                        val stamp = container.repository().stampInfo(findingId)
                        if (stamp == null) {
                            Refused(RepoCodes.NOT_FOUND, findingId)
                        } else {
                            when (val encoded = PhotoEncoder.encode(shot.bitmap, shot.rotationDegrees, stamp)) {
                                is PhotoEncoder.Encoded -> {
                                    val result = container.repository().addPhoto(
                                        findingId, encoded.bytes, encoded.width, encoded.height, encoded.quality, encoded.reduced,
                                        encoded.stampEndPx, encoded.stampFontPx,
                                    )
                                    result as? Refused
                                }
                                is PhotoEncoder.TooBig -> Refused(encoded.code)
                            }
                        }
                    } finally {
                        shot.bitmap.recycle()
                    }
                }
            } catch (e: CaptureFailed) {
                Refused(RepoCodes.CAMERA_CAPTURE, e.message ?: "")
            }
            saving = false
            error = refusal?.let { Messages.forCode(it.code, it.detail) }
            refresh()
        }
    }
}

/** Decodes a stored photo to about [target] px on its long side without ever making a thumbnail file (4.7). */
object PhotoThumbnails {
    fun decode(container: AppContainer, relPath: String, target: Int): Bitmap? {
        val folder = container.photoFolder
        if (!folder.exists(relPath)) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        folder.open(relPath).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return folder.open(relPath).use { BitmapFactory.decodeStream(it, null, options) }
    }
}

/**
 * Route `camera/{findingId}` (4.7): the preview, shutter, flash, pinch to zoom, tap to focus, "Done", the newest photo and the count.
 * On open the camera permission is asked for (C13); refused, `camera-denied` and `camera-open-settings` show and nothing else.
 */
@Composable
fun CameraScreen(container: AppContainer, findingId: String, done: () -> Unit) {
    val vm: CameraViewModel = viewModel { CameraViewModel(container, findingId) }
    ScreenFrame(title = "Camera", modifier = Modifier.testTag("camera")) {
        WithCameraPermission(container, onStart = { vm.refresh() }) { CameraBody(container, vm, done) }
    }
}

/**
 * The camera permission step shared by the camera screen and the fast mode Photo step (stage 6 4.5, 5): on open the permission is asked for
 * (C13) and [onStart] runs; refused, `camera-denied` and `camera-open-settings` show and nothing else; allowed, [content] shows.
 */
@Composable
fun WithCameraPermission(container: AppContainer, onStart: () -> Unit = {}, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current

    fun granted(): Boolean = container.cameraPermissionOverride
        ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)

    var allowed by remember { mutableStateOf(granted()) }
    var asked by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = granted()
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!granted()) {
            if (container.cameraPermissionOverride == null) request.launch(Manifest.permission.CAMERA) else asked = true
        }
        onStart()
    }
    // Coming back from the phone's settings with the permission now given.
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = granted()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    if (!allowed) {
        if (asked) {
            Text(Messages.CAMERA_DENIED, modifier = Modifier.padding(vertical = 8.dp).testTag("camera-denied"))
            Button(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                },
                modifier = Modifier.testTag("camera-open-settings"),
            ) { Text("Open settings") }
        }
    } else {
        content()
    }
}

/** The live preview with tap to focus and pinch to zoom, shared by the camera screen and the fast mode Photo step (stage 6 4.5, 5). */
@Composable
fun CameraPreviewBox(source: CameraSource, onError: (String) -> Unit, modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current
    Box(modifier.fillMaxWidth()) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).also { view -> source.bind(owner, view, onError) }
            },
            modifier = Modifier.fillMaxSize()
                .testTag("camera-preview")
                .pointerInput(source) { detectTapGestures { source.focus(it.x, it.y) } }
                .pointerInput(source) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) source.zoom(zoom) } },
        )
    }
}

@Composable
private fun CameraBody(container: AppContainer, vm: CameraViewModel, done: () -> Unit) {
    val source = remember { container.cameraSource() }
    var flash by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    DisposableEffect(source) { onDispose { source.release() } }
    val limit = vm.count >= Photos.MAX_PER_FINDING

    Column(Modifier.fillMaxSize()) {
        if (vm.lowSpace) {
            Text(Messages.LOW_SPACE, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp).testTag("camera-low-space"))
        }
        CameraPreviewBox(source, onError = { vm.cameraError(it) }, modifier = Modifier.weight(1f))
        ErrorText(vm.error)
        if (vm.saving) Text("Saving...", modifier = Modifier.testTag("camera-saving").padding(vertical = 4.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = {
                    flash = when (flash) {
                        ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                        ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                        else -> ImageCapture.FLASH_MODE_OFF
                    }
                    source.setFlash(flash)
                },
                modifier = Modifier.testTag("camera-flash"),
            ) {
                Text(
                    when (flash) {
                        ImageCapture.FLASH_MODE_AUTO -> "Flash: auto"
                        ImageCapture.FLASH_MODE_ON -> "Flash: on"
                        else -> "Flash: off"
                    },
                )
            }
            Button(onClick = { vm.shoot(source) }, enabled = !vm.saving && !limit, modifier = Modifier.testTag("camera-shutter")) { Text("Take") }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                vm.last?.let {
                    Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(48.dp).testTag("camera-last"))
                }
                Text(photoCountText(vm.count) ?: "0 photos", modifier = Modifier.testTag("camera-count"))
            }
            TextButton(onClick = done, modifier = Modifier.testTag("camera-done")) { Text("Done") }
        }
        if (limit) Text(Messages.PHOTO_LIMIT, modifier = Modifier.testTag("camera-limit").padding(bottom = 8.dp))
    }
}

/** "3 photos", "1 photo", or null when there are none (4.7). */
fun photoCountText(count: Int): String? = when (count) {
    0 -> null
    1 -> "1 photo"
    else -> "$count photos"
}
