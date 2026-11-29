package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.DeleteText
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Photo
import com.streamlinemyjob.inspect.data.Refused
import kotlinx.coroutines.launch

/** The longest side the viewer decodes a photo to: a stored photo is at most 2,000 px (4.2), so it is shown whole. */
private const val VIEW_PX = 2048

/**
 * The photo viewer's state (designs/stage-2-camera.md 4.7): the photos of the finding the opened photo belongs to, in position order, the
 * place of the opened one, and the delete dialog. Deleting the current photo reads the list again; deleting the last one finishes the screen.
 */
class PhotoViewerViewModel(private val container: AppContainer, private val photoId: String) : ViewModel() {
    var photos by mutableStateOf<List<Photo>>(emptyList())
        private set
    var startIndex by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set
    var confirming by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Reads the opened photo's finding's photos; [gone] is called if the photo no longer exists. */
    fun load(gone: () -> Unit) {
        viewModelScope.launch {
            val opened = io { container.repository().photo(photoId) }
            if (opened == null) {
                gone()
                return@launch
            }
            val all = io { container.repository().photosForFinding(opened.findingId) }
            photos = all
            startIndex = all.indexOfFirst { it.id == photoId }.coerceAtLeast(0)
            loaded = true
        }
    }

    fun askDelete() {
        confirming = true
    }

    fun cancelDelete() {
        confirming = false
    }

    /** Deletes [id] (row and file, the rest renumbered), then reads the list again; the last photo going finishes the screen with [done]. */
    fun delete(id: String, done: () -> Unit) {
        viewModelScope.launch {
            val findingId = photos.firstOrNull { it.id == id }?.findingId
            val result = io { container.repository().deletePhoto(id) }
            confirming = false
            when (result) {
                is Refused -> error = Messages.forCode(result.code, result.detail)
                is Ok -> {
                    error = null
                    val rest = if (findingId == null) emptyList() else io { container.repository().photosForFinding(findingId) }
                    if (rest.isEmpty()) done() else photos = rest
                }
            }
        }
    }
}

/** What a page has read from the folder: the picture, or null when the file is not there. */
private class PagePicture(val bitmap: Bitmap?)

/**
 * Route `photo/{photoId}` (4.7): `photo-viewer` is the pager, full screen, one photo per page (`photo-page:<id>`), swiped through in position
 * order, pinch to zoom and drag when zoomed; `photo-delete` asks "Delete this photo?" (`confirm`, `cancel`). A photo whose file is missing from
 * the photo folder shows its own text (`photo-viewer-missing`) and Delete is still offered. Deleting the last photo goes back to the finding.
 */
@Composable
fun PhotoViewerScreen(container: AppContainer, photoId: String, done: () -> Unit) {
    val vm: PhotoViewerViewModel = viewModel { PhotoViewerViewModel(container, photoId) }
    LaunchedEffect(Unit) { vm.load(gone = done) }
    val pager = rememberPagerState(initialPage = vm.startIndex, pageCount = { vm.photos.size })
    // The pager is built before the list is read; once it is, go to the opened photo.
    LaunchedEffect(vm.loaded) { if (vm.loaded) pager.scrollToPage(vm.startIndex) }
    val current = vm.photos.getOrNull(pager.currentPage)
    ScreenFrame(
        title = "Photo",
        actions = {
            TextButton(onClick = vm::askDelete, enabled = current != null, modifier = Modifier.testTag("photo-delete")) { Text("Delete") }
        },
    ) {
        ErrorText(vm.error)
        if (vm.loaded && vm.photos.isNotEmpty()) {
            Text(
                "${pager.currentPage + 1} of ${vm.photos.size}",
                modifier = Modifier.padding(bottom = 4.dp).testTag("photo-position"),
                style = MaterialTheme.typography.labelLarge,
            )
            HorizontalPager(
                state = pager,
                key = { vm.photos.getOrNull(it)?.id ?: it },
                modifier = Modifier.fillMaxSize().testTag("photo-viewer"),
            ) { page ->
                val photo = vm.photos.getOrNull(page)
                if (photo != null) PhotoPage(container, photo)
            }
        }
    }
    if (vm.confirming && current != null) {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(DeleteText.PHOTO_TITLE) },
            text = { Text(DeleteText.PHOTO_BODY) },
            confirmButton = { TextButton(onClick = { vm.delete(current.id, done) }, modifier = Modifier.testTag("confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}

/** One page: the photo read from the folder (off the main thread), or the missing-file text. */
@Composable
private fun PhotoPage(container: AppContainer, photo: Photo) {
    val picture by produceState<PagePicture?>(null, photo.relPath) {
        value = io { PagePicture(try { PhotoThumbnails.decode(container, photo.relPath, VIEW_PX) } catch (e: Exception) { null }) }
    }
    Box(Modifier.fillMaxSize().testTag("photo-page:${photo.id}"), contentAlignment = Alignment.Center) {
        val loaded = picture
        when {
            loaded == null -> Unit
            loaded.bitmap == null -> Text(DeleteText.PHOTO_MISSING, modifier = Modifier.testTag("photo-viewer-missing").padding(16.dp))
            else -> ZoomableImage(loaded.bitmap)
        }
    }
}

/**
 * Shows [bitmap] whole; two fingers zoom (1 to 5 times) and, once zoomed, one finger drags it. At the normal size a single finger is left
 * alone, so the pager's swipe works; zoomed in, the drag is taken here and does not turn the page.
 */
@Composable
private fun ZoomableImage(bitmap: Bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            val maxX = size.width * (scale - 1f) / 2f
                            val maxY = size.height * (scale - 1f) / 2f
                            offset = if (scale <= 1f) Offset.Zero else Offset(
                                (offset.x + event.calculatePan().x).coerceIn(-maxX, maxX),
                                (offset.y + event.calculatePan().y).coerceIn(-maxY, maxY),
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
        )
    }
}
