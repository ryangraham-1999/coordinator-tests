@file:OptIn(ExperimentalLayoutApi::class)

package com.streamlinemyjob.inspect.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.FindingText
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.Rules
import com.streamlinemyjob.inspect.core.Text as CoreText
import com.streamlinemyjob.inspect.core.DeleteText
import com.streamlinemyjob.inspect.data.Dot
import com.streamlinemyjob.inspect.data.OfferedList
import com.streamlinemyjob.inspect.data.OfferedValue
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.data.TapResult
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.photo.GalleryImport
import com.streamlinemyjob.inspect.photo.HintStore
import com.streamlinemyjob.inspect.photo.PhotoDamageLabel
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The finding editor (4.16, 4.25): the car drawing and its status line, area list tabs and chips, damage
 * chips, action chips with "No action" first, a note, Save, and (when editing) Delete.
 *
 * A tap on the drawing picks the area of the part under it and puts the dot there; picking a chip from
 * the lists clears the dot (C17); a dot can also be removed on its own (`dot-remove`).
 *
 * The area and damage must be picked. The action is optional (C3, 4.29): a new finding starts with no
 * action chip selected ("Action not chosen yet") and saves that way; tapping the selected chip again
 * unselects it.
 */
class FindingEditorViewModel(
    private val container: AppContainer,
    private val inspectionId: String,
    private val findingId: String?,
    private val startDot: Dot? = null,
) : ViewModel() {
    var loaded by mutableStateOf(false)
        private set
    var areaLists by mutableStateOf<List<OfferedList>>(emptyList())
        private set
    var areaValues by mutableStateOf<List<OfferedValue>>(emptyList())
        private set
    var damageValues by mutableStateOf<List<OfferedValue>>(emptyList())
        private set
    var actionValues by mutableStateOf<List<OfferedValue>>(emptyList())
        private set

    var area by mutableStateOf<String?>(null)
        private set
    var damage by mutableStateOf<String?>(null)

    /** The finding's dot (4.24): fractions of the drawing, or null. Saved with the finding. */
    var dot by mutableStateOf<Dot?>(null)
        private set

    /** The part to highlight: the one the current area came from (4.25). */
    var region by mutableStateOf<String?>(null)
        private set

    /** What the last tap or pick did, for the `drawing-status` line. */
    var status by mutableStateOf<DrawingStatus>(DrawingStatus.None)
        private set
    private var misses = 0

    /** The action state (4.29): a new finding starts "not chosen yet", with no chip selected. */
    var action by mutableStateOf<ActionChoice>(ActionChoice.NotChosen)
        private set

    var note by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
        private set

    /** Set while the same-area dialog is open: the question it asks. */
    var sameAreaQuestion by mutableStateOf<String?>(null)
        private set
    var confirmingDelete by mutableStateOf(false)
        private set

    /** How many photos the delete would remove, read when the dialog opens (4.7, C8). */
    var deletePhotos by mutableStateOf(0)
        private set

    /** The finding's photos in position order, with a small picture each (4.7); empty for a finding not saved yet. */
    var photos by mutableStateOf<List<PhotoItem>>(emptyList())
        private set

    /** What to do once the finding is saved, when the save was started by "Take photo" (the same-area dialog goes on with it). */
    private var afterSave: ((String) -> Unit)? = null

    /** Reads the finding's photos and decodes each to about 240 px (never a stored thumbnail file). A photo whose file is gone shows as missing. */
    fun loadPhotos() {
        val id = findingId ?: return
        viewModelScope.launch {
            photos = io {
                container.repository().photosForFinding(id).map { PhotoItem(it.id, try { PhotoThumbnails.decode(container, it.relPath, 240) } catch (e: Exception) { null }) }
            }
        }
    }

    /** Drops [photoId] at [toPosition] (C5): `movePhoto` once, then the strip is read again. */
    fun movePhoto(photoId: String, toPosition: Int) {
        viewModelScope.launch {
            val result = io { container.repository().movePhoto(photoId, toPosition) }
            if (result is Ok) container.hints.dismiss(HintStore.MOVE_PHOTO) // they know how now
            if (result is Refused) error = Messages.forCode(result.code, result.detail)
            loadPhotos()
        }
    }

    /** True while pictures from the gallery are being decoded, stamped and saved (4.7a). */
    var addingFromGallery by mutableStateOf(false)
        private set

    /** The limit's text, shown when "Add from gallery" is tapped on a finding that already has 20 photos (4.7a). */
    fun showPhotoLimit() {
        error = Messages.PHOTO_LIMIT
    }

    /**
     * 4.7a: adds the pictures the gallery picker returned (or the debug hook's list) to this finding, one by one, stopping at 20. What went
     * wrong is shown in `error`; the pictures that could be added are added.
     */
    fun addFromGallery(resolver: android.content.ContentResolver, uris: List<Uri>) {
        val id = findingId ?: return
        if (uris.isEmpty() || addingFromGallery) return
        addingFromGallery = true
        error = null
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.Default) { GalleryImport.import(container, resolver, id, uris) }
            addingFromGallery = false
            error = outcome.message
            loadPhotos()
        }
    }

    /**
     * "Take photo" is allowed on a finding being edited, and on a new one once its area is picked (C1; S4.8b: the damage type can come
     * later, because the stamp needs the area but not the damage).
     */
    val canTakePhoto: Boolean get() = findingId != null || area != null

    /** S4.8b: the line under the photo buttons while they cannot be used yet, saying what to pick first; null when they can. */
    val photoNeeds: String? get() = if (canTakePhoto) null else PHOTO_NEEDS_AREA

    /** S4.8b: true while the finding's photos are being stamped again with its damage type, after Save. */
    var relabelling by mutableStateOf(false)
        private set

    /**
     * "Take photo" (4.7, C1): a new finding is saved first, as Save would (the same-area question included), so no photo is ever held for
     * an unsaved finding. Then [go] is told the finding's id, whether it was just made (the editor must become its edit screen), and whether
     * the photo folder is ready; with no ready folder the folder screen comes before the camera (4.12).
     */
    fun takePhoto(go: (findingId: String, wasNew: Boolean, folderReady: Boolean) -> Unit) {
        val existing = findingId
        if (existing != null) {
            viewModelScope.launch { go(existing, false, io { container.photoFolder.isReady() }) }
        } else {
            val continuation: (String) -> Unit = { id ->
                viewModelScope.launch { go(id, true, io { container.photoFolder.isReady() }) }
            }
            afterSave = continuation
            saveThen(false, needDamage = false, saved = continuation)
        }
    }

    /** The same-area dialog's "Add another": goes on with whatever started the save. */
    fun confirmSameArea(saved: () -> Unit) {
        val continuation = afterSave
        if (continuation != null) saveThen(true, needDamage = false, saved = continuation) else save(true, saved)
    }

    /** What the editor opened with (4.8): the area, damage, dot, action and note. Photos are not part of it (a photo is saved when taken). */
    private val tracker = ChangeTracker { listOf(area, damage, dot, action, note) }
    val guard = DiscardGuard { tracker.changed }

    fun load() {
        if (loaded) return
        viewModelScope.launch {
            val data = io {
                val repository = container.repository()
                val old = findingId?.let { repository.finding(it) }
                Loaded(
                    old,
                    repository.offeredLists(Role.AREA, old?.areaValueId),
                    repository.offeredValues(Role.AREA, old?.areaValueId),
                    repository.offeredValues(Role.DAMAGE, old?.damageValueId),
                    repository.offeredValues(Role.ACTION, old?.actionValueId),
                    resolveStart(repository, old),
                )
            }
            areaLists = data.areaLists
            areaValues = data.areaValues
            damageValues = data.damageValues
            actionValues = data.actionValues
            data.start?.let {
                area = it.area
                dot = it.dot
                region = it.region
                status = DrawingStatus.Area(it.label)
            }
            data.old?.let {
                area = it.areaValueId
                damage = it.damageValueId
                action = when {
                    it.actionValueId != null -> ActionChoice.Value(it.actionValueId)
                    it.noAction -> ActionChoice.NoAction
                    else -> ActionChoice.NotChosen
                }
                note = it.note ?: ""
            }
            loaded = true
            tracker.markOpened()
        }
    }

    private class Loaded(
        val old: com.streamlinemyjob.inspect.data.Finding?,
        val areaLists: List<OfferedList>,
        val areaValues: List<OfferedValue>,
        val damageValues: List<OfferedValue>,
        val actionValues: List<OfferedValue>,
        val start: Start?,
    )

    /** What a finding starts with from its dot: the area it picks, the dot and the part. */
    private class Start(val area: String, val dot: Dot?, val region: String?, val label: String)

    /**
     * A new finding that began with a tap on the Inspection screen starts with that tap's area and dot (4.28).
     * An existing finding keeps its own dot; its part is highlighted only if the dot still resolves to a part
     * linked to the finding's area (4.25).
     */
    private fun resolveStart(repository: com.streamlinemyjob.inspect.data.Repository, old: com.streamlinemyjob.inspect.data.Finding?): Start? {
        if (old != null) {
            val oldDot = if (old.dotX != null && old.dotY != null && old.dotDrawing == container.drawing.id) Dot(old.dotX, old.dotY) else null
            val tap = oldDot?.let { repository.resolveTap(it.x, it.y) }
            val highlighted = (tap as? TapResult.Picked)?.takeIf { it.valueId == old.areaValueId }?.regionId
            return Start(old.areaValueId, oldDot, highlighted, repository.areaLabel(old.areaValueId) ?: "")
        }
        val d = startDot ?: return null
        val tap = repository.resolveTap(d.x, d.y) as? TapResult.Picked ?: return null
        return Start(tap.valueId, d, tap.regionId, repository.areaLabel(tap.valueId) ?: "")
    }

    /** The area chosen from the lists (4.25, C17): clears the dot, and the line shows the area. */
    fun pickArea(valueId: String) {
        area = valueId
        dot = null
        region = null
        viewModelScope.launch { status = DrawingStatus.Area(io { container.repository().areaLabel(valueId) } ?: "") }
    }

    /** Removes the dot and keeps the area (C17): a wrong dot is removed and the car tapped again. */
    fun removeDot() {
        dot = null
        region = null
    }

    /** A tap on the drawing at ([unitsX], [unitsY]) drawing units (4.25). */
    fun tapDrawing(unitsX: Double, unitsY: Double) {
        val drawing = container.drawing
        val fx = unitsX / drawing.width
        val fy = unitsY / drawing.height
        viewModelScope.launch {
            val (tap, label) = io {
                val repository = container.repository()
                val tap = repository.resolveTap(fx, fy)
                val value = when (tap) {
                    is TapResult.Picked -> tap.valueId
                    is TapResult.Removed -> tap.valueId
                    else -> null
                }
                tap to value?.let { repository.areaLabel(it) }
            }
            when (tap) {
                is TapResult.Picked -> {
                    area = tap.valueId
                    dot = Dot(fx, fy)
                    region = tap.regionId
                    status = DrawingStatus.Area(label ?: "")
                }
                is TapResult.NotLinked -> status = DrawingStatus.NotLinked(DrawingTexts.NOT_LINKED_EDITOR)
                is TapResult.Removed -> status = DrawingStatus.Removed(DrawingTexts.removedEditor(label ?: ""))
                TapResult.Outside -> status = DrawingStatus.Missed(++misses)
            }
        }
    }

    /** Taps an action chip (4.29, C36): a chip that is not selected is selected (and any other is unselected); the selected chip is unselected, so the action is not chosen yet again. */
    fun tapAction(tapped: ActionChoice) {
        action = if (action == tapped) ActionChoice.NotChosen else tapped
    }

    fun save(confirmedSameArea: Boolean, saved: () -> Unit) {
        afterSave = null
        saveThen(confirmedSameArea, needDamage = true) { id ->
            // S4.8b: photos taken before the damage type was picked are stamped again with it, then the editor closes.
            relabelling = true
            viewModelScope.launch {
                withContext(Dispatchers.Default) { PhotoDamageLabel.run(container, id) }
                relabelling = false
                saved()
            }
        }
    }

    /** Save asks for the area and the damage type; "Take photo" ([needDamage] false, S4.8b) only for the area. */
    private fun saveThen(confirmedSameArea: Boolean, needDamage: Boolean, saved: (String) -> Unit) {
        val a = area
        val d = damage
        error = when {
            a == null -> "Pick an area."
            d == null && needDamage -> "Pick a damage type."
            else -> null
        }
        if (a == null || (d == null && needDamage)) return
        val choice = action
        val typedNote = note
        val dotNow = dot
        viewModelScope.launch {
            val result = io {
                val repository = container.repository()
                if (findingId == null) {
                    repository.addFinding(inspectionId, a, d, choice, typedNote, confirmedSameArea, dotNow)
                } else {
                    repository.editFinding(findingId, a, d, choice, typedNote, confirmedSameArea, dotNow)
                }
            }
            when (result) {
                is Ok -> {
                    // Saved: the screen stays open for "Take photo" and "Add from gallery", and then holds what is stored (nothing to discard).
                    tracker.markOpened()
                    sameAreaQuestion = null
                    afterSave = null
                    saved(result.value)
                }
                is Refused -> if (result.code == RepoCodes.SAME_AREA_UNCONFIRMED) {
                    error = null
                    val existing = io { container.repository().resolvedFinding(result.detail) }
                    sameAreaQuestion = existing?.let { FindingText.sameAreaQuestion(it.view) } ?: "This area already has a finding. Add another?"
                } else {
                    sameAreaQuestion = null
                    error = Messages.forCode(result.code, result.detail)
                }
            }
        }
    }

    fun changeInstead() {
        sameAreaQuestion = null
        afterSave = null
    }

    fun askDelete() {
        val id = findingId ?: return
        viewModelScope.launch {
            deletePhotos = io { container.repository().photoCount(id) }
            confirmingDelete = true
        }
    }

    fun cancelDelete() {
        confirmingDelete = false
    }

    fun delete(deleted: () -> Unit) {
        val id = findingId ?: return
        viewModelScope.launch {
            val result = io { container.repository().deleteFinding(id) }
            confirmingDelete = false
            when (result) {
                is Ok -> deleted()
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }
}

@Composable
fun FindingEditorScreen(
    container: AppContainer,
    inspectionId: String,
    findingId: String?,
    done: () -> Unit,
    startDot: Dot? = null,
    openCamera: (findingId: String, wasNew: Boolean, folderReady: Boolean) -> Unit = { _, _, _ -> },
    openPhoto: (photoId: String) -> Unit = {},
    openGallery: (findingId: String, wasNew: Boolean, folderReady: Boolean) -> Unit = { _, _, _ -> },
    startGallery: Boolean = false,
    galleryStarted: () -> Unit = {},
) {
    val vm: FindingEditorViewModel = viewModel { FindingEditorViewModel(container, inspectionId, findingId, startDot) }
    val resolver = LocalContext.current.contentResolver
    val remaining = Photos.MAX_PER_FINDING - vm.photos.size
    val takePicked = { uris: List<Uri> -> vm.addFromGallery(resolver, uris) }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxOf(2, remaining))) { takePicked(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { takePicked(listOfNotNull(it)) }
    // 4.7a: the picker is asked for as many pictures as the finding has room for; with the debug hook set, its list stands in for the picker.
    val pick = {
        val hook = container.galleryPickOverride
        when {
            remaining <= 0 -> vm.showPhotoLimit()
            hook != null -> takePicked(hook())
            remaining >= 2 -> pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            else -> pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    var hintCounted by rememberSaveable { mutableStateOf(false) }
    var showHint by remember { mutableStateOf(false) }
    LaunchedEffect(vm.photos.size) {
        if (vm.photos.size >= 2 && !hintCounted && container.hints.wanted(HintStore.MOVE_PHOTO)) {
            hintCounted = true
            container.hints.shown(HintStore.MOVE_PHOTO)
            showHint = true
        }
    }
    var pickerOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.load()
        vm.loadPhotos() // also when coming back from the camera
    }
    // A new finding saved by "Add from gallery" is this screen again in edit mode (C1), and so is the finding after the folder screen
    // that "Add from gallery" sent the owner to (4.12, like the camera): the picker opens now, once.
    LaunchedEffect(startGallery) {
        if (!startGallery) {
            pickerOpened = false
        } else if (!pickerOpened) {
            pickerOpened = true
            pick()
            galleryStarted()
        }
    }
    val formScroll = rememberScrollState()
    ScreenFrame(
        title = if (findingId == null) "New finding" else "Edit finding",
        guard = vm.guard,
        menu = if (findingId != null) listOf(MenuItem("finding-delete", "Delete", destructive = true, onClick = vm::askDelete)) else emptyList(),
        bottomAction = if (vm.loaded) BottomAction("save", "Save", enabled = !vm.relabelling) { vm.save(false, done) } else null,
        scroll = if (vm.loaded) formScroll else null,
    ) {
        if (vm.loaded) {
            Column(Modifier.fillMaxWidth().verticalScroll(formScroll).testTag("finding-form")) {
                CarDrawing(container.drawing, selectedRegion = vm.region, dot = vm.dot, onTap = vm::tapDrawing)
                DrawingStatusLine(vm.status)
                if (vm.dot != null) {
                    TextButton(onClick = vm::removeDot, modifier = Modifier.testTag("dot-remove")) { Text("Remove dot") }
                }
                // S4.8b: the photos come first, above every list of chips, so they can be looked at while the area, damage and action are picked.
                Heading("Photos")
                photoCountText(vm.photos.size)?.let { Text(it, modifier = Modifier.testTag("photo-count").padding(bottom = 4.dp)) }
                if (vm.photos.isNotEmpty()) {
                    PhotoStrip(vm.photos, onMove = vm::movePhoto, onOpen = openPhoto, onPickedUp = { container.liftCount++ })
                    // The first few times a finding with two or more photos is open, a line says photos can be moved (4.7, C5).
                    if (showHint) {
                        Text(HintStore.MOVE_PHOTO_TEXT, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("photo-hint").padding(bottom = 4.dp))
                    }
                }
                // S4.8b: the two photo buttons side by side, each half the width, with a gap between them.
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.takePhoto(openCamera) },
                        enabled = vm.canTakePhoto,
                        modifier = Modifier.weight(1f).testTag("photo-take"),
                    ) {
                        Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("Take photo")
                    }
                    Button(
                        onClick = {
                            vm.takePhoto { id, wasNew, ready -> if (!wasNew && ready) pick() else openGallery(id, wasNew, ready) }
                        },
                        enabled = vm.canTakePhoto && !vm.addingFromGallery,
                        modifier = Modifier.weight(1f).testTag("photo-gallery"),
                    ) {
                        Icon(AppIcons.Gallery, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("Gallery")
                    }
                }
                vm.photoNeeds?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("photo-needs").padding(top = 4.dp)) }
                if (vm.addingFromGallery) Text("Adding photos...", modifier = Modifier.testTag("gallery-saving").padding(vertical = 4.dp))
                if (vm.relabelling) Text("Adding the damage type to the photo labels...", modifier = Modifier.testTag("photo-relabelling").padding(vertical = 4.dp))
                Heading("Or pick from the list")
                AreaPicker(vm.areaLists, vm.areaValues, vm.area, onPick = vm::pickArea)
                Heading("Damage")
                Chips(vm.damageValues, vm.damage) { vm.damage = it }
                Heading("Action")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(CHIP_GAP), verticalArrangement = Arrangement.spacedBy(CHIP_GAP)) {
                    FilterChip(
                        selected = vm.action == ActionChoice.NoAction,
                        onClick = { vm.tapAction(ActionChoice.NoAction) },
                        label = { Text(FindingText.NO_ACTION) },
                        modifier = Modifier.testTag("action-none"),
                    )
                    for (value in vm.actionValues) {
                        FilterChip(
                            selected = (vm.action as? ActionChoice.Value)?.valueId == value.valueId,
                            onClick = { vm.tapAction(ActionChoice.Value(value.valueId)) },
                            label = { Text(markedName(value.name, value.valueRemoved)) },
                            modifier = Modifier.testTag("value:${value.valueId}"),
                        )
                    }
                }
                OutlinedTextField(
                    value = vm.note,
                    onValueChange = { vm.note = it },
                    label = { Text("Note") },
                    supportingText = { Text("${CoreText.codePoints(vm.note)}/${Rules.NOTE_MAX}") },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("note-input"),
                )
                ErrorText(vm.error)
            }
        }
    }
    vm.sameAreaQuestion?.let { text ->
        AlertDialog(
            onDismissRequest = vm::changeInstead,
            modifier = Modifier.testTag("warning-dialog"),
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { vm.confirmSameArea(done) }, modifier = Modifier.testTag("confirm")) { Text("Add another") } },
            dismissButton = { TextButton(onClick = vm::changeInstead, modifier = Modifier.testTag("cancel")) { Text("Change") } },
        )
    }
    if (vm.confirmingDelete) {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(DeleteText.FINDING_TITLE) },
            text = DeleteText.findingBody(vm.deletePhotos)?.let { body -> { Text(body, modifier = Modifier.testTag("delete-text")) } },
            confirmButton = { TextButton(onClick = { vm.delete(done) }, modifier = Modifier.testTag("confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}

/** S4.8b: what the line under the photo buttons says while no area is picked on a new finding. */
const val PHOTO_NEEDS_AREA = "Pick the area on the car or from the list to add photos."

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

/** One chip per offered value, tagged `value:<valueId>`. */
@Composable
private fun Chips(values: List<OfferedValue>, selected: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(CHIP_GAP), verticalArrangement = Arrangement.spacedBy(CHIP_GAP)) {
        for (value in values) {
            FilterChip(
                selected = value.valueId == selected,
                onClick = { onPick(value.valueId) },
                label = { Text(markedName(value.name, value.valueRemoved)) },
                modifier = Modifier.testTag("value:${value.valueId}"),
            )
        }
    }
}
