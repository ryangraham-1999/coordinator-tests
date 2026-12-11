package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.photo.CameraSource
import com.streamlinemyjob.inspect.photo.CaptureFailed
import com.streamlinemyjob.inspect.photo.PendingPhotos
import kotlinx.coroutines.launch

/**
 * The Photo step's state (designs/stage-6-fast-mode.md 4.5): the session's pending photos with a small picture each, and any refusal.
 * Nothing here touches the database or the photo folder; the photos are only kept in the app's cache until Save.
 */
class FastPhotoViewModel(private val container: AppContainer, val session: String) : ViewModel() {
    class Item(val pending: PendingPhotos.Pending, val thumb: Bitmap?)

    var items by mutableStateOf<List<Item>>(emptyList())
        private set
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val pending get() = container.pending

    fun refresh() {
        viewModelScope.launch {
            items = io { pending.list(session).map { Item(it, pending.thumbnail(it, 160)) } }
        }
    }

    fun cameraError(text: String) {
        error = text
    }

    /** The shutter: keep the shot as the session's next pending photo, unencoded. Past the limit it says so and keeps nothing. */
    fun shoot(source: CameraSource) {
        if (saving) return
        if (items.size >= Photos.MAX_PER_FINDING) {
            error = Messages.PHOTO_LIMIT
            return
        }
        saving = true
        error = null
        viewModelScope.launch {
            try {
                val shot = source.takeShot()
                try {
                    io { pending.add(session, shot) }
                } finally {
                    shot.bitmap.recycle()
                }
            } catch (e: CaptureFailed) {
                error = Messages.forCode(RepoCodes.CAMERA_CAPTURE, e.message ?: "")
            } catch (e: Exception) {
                error = Messages.forCode(RepoCodes.CAMERA_CAPTURE, e.message ?: "")
            }
            saving = false
            refresh()
        }
    }

    fun delete(p: PendingPhotos.Pending) {
        viewModelScope.launch {
            io { pending.delete(p) }
            refresh()
        }
    }

    /** Discard: the session's folder is deleted, then [after] runs. */
    fun discard(after: () -> Unit) {
        viewModelScope.launch {
            io { pending.deleteSession(session) }
            after()
        }
    }
}

/**
 * The Photo step of fast mode (4.5): today's camera view with a strip of the pending photos, a "Take another" shutter and a Next button that is
 * off until at least one photo is taken. A photo in the strip is deleted by a long press ("Delete this photo?"). Leaving before Save (Back, the
 * phone's Back or the home icon) with photos taken asks "Discard this finding and its photos?" and, on Discard, deletes the pending folder.
 * [next] is what Next does; the following finding steps are built in later steps, so until then the route that hosts this screen gives it nothing to do.
 */
@Composable
fun FastPhotoScreen(
    container: AppContainer, step: FastStep, next: () -> Unit, leave: () -> Unit,
    session: String = rememberSaveable { container.pending.newSession() },
) {
    val vm: FastPhotoViewModel = viewModel(key = "fast-photo-$session") { FastPhotoViewModel(container, session) }
    val nav = LocalNav.current
    val source = remember { container.cameraSource() }
    DisposableEffect(source) { onDispose { source.release() } }
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    var deleting by remember { mutableStateOf<PendingPhotos.Pending?>(null) }
    val limit = vm.items.size >= Photos.MAX_PER_FINDING

    val back: () -> Unit = leave
    val home: () -> Unit = {
        if (nav != null && !nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) { popUpTo(0) }
    }
    fun guarded(go: () -> Unit) {
        if (vm.items.isEmpty()) vm.discard(go) else asking = go
    }
    BackHandler(enabled = true) { guarded(back) }

    ScreenFrame(
        title = step.label,
        modifier = Modifier.testTag("fast-photo"),
        onBack = { guarded(back) },
        onHome = { guarded(home) },
        bottomAction = BottomAction("pending-next", "Next", enabled = vm.items.isNotEmpty(), onClick = next),
    ) {
        Text(FastMode.findingStepText(1), modifier = Modifier.padding(bottom = 4.dp).testTag("fast-step-text"))
        WithCameraPermission(container, onStart = { vm.refresh() }) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                CameraPreviewBox(source, onError = { vm.cameraError(it) }, modifier = Modifier.weight(1f))
                ErrorText(vm.error)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (item in vm.items) {
                        item.thumb?.let { bmp ->
                            Image(
                                bmp.asImageBitmap(), contentDescription = "Pending photo ${item.pending.number}",
                                modifier = Modifier.size(56.dp).testTag("pending-thumb:${item.pending.number}")
                                    .pointerInput(item.pending.number) { detectTapGestures(onLongPress = { deleting = item.pending }) },
                            )
                        } ?: Text("Photo ${item.pending.number}", modifier = Modifier.testTag("pending-thumb:${item.pending.number}")
                            .pointerInput(item.pending.number) { detectTapGestures(onLongPress = { deleting = item.pending }) })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(photoCountText(vm.items.size) ?: "0 photos", modifier = Modifier.testTag("pending-count"))
                    Button(onClick = { vm.shoot(source) }, enabled = !vm.saving && !limit, modifier = Modifier.testTag("pending-shutter")) {
                        Text(if (vm.items.isEmpty()) "Take photo" else "Take another")
                    }
                }
                if (limit) Text(Messages.PHOTO_LIMIT, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("pending-limit").padding(bottom = 8.dp))
            }
        }
    }

    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this photo?", modifier = Modifier.testTag("pending-delete-dialog")) },
            confirmButton = { TextButton(onClick = { deleting = null; vm.delete(p) }, modifier = Modifier.testTag("pending-delete-confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }, modifier = Modifier.testTag("pending-delete-cancel")) { Text("Keep it") } },
        )
    }
    asking?.let { go ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Discard this finding and its photos?", modifier = Modifier.testTag("fast-discard-dialog")) },
            confirmButton = { TextButton(onClick = { asking = null; vm.discard(go) }, modifier = Modifier.testTag("fast-discard")) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { asking = null }, modifier = Modifier.testTag("fast-keep")) { Text("Keep going") } },
        )
    }
}
