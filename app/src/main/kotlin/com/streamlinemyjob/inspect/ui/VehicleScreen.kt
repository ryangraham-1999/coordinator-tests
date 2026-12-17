package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.ui.theme.Plate
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Dates
import com.streamlinemyjob.inspect.core.Mileage
import com.streamlinemyjob.inspect.core.DeleteText
import com.streamlinemyjob.inspect.data.Inspection
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.Vehicle
import com.streamlinemyjob.inspect.data.VehicleCounts
import com.streamlinemyjob.inspect.data.VehicleNote
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import com.streamlinemyjob.inspect.core.Rules
import com.streamlinemyjob.inspect.core.Text as CoreText
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/** Vehicle (4.16): reg, Edit, Delete with counts, inspections (date, mileage), "New inspection". */
class VehicleViewModel(private val container: AppContainer, private val vehicleId: String) : ViewModel() {
    var vehicle by mutableStateOf<Vehicle?>(null)
        private set
    var inspections by mutableStateOf<List<Inspection>>(emptyList())
        private set

    /** Every dot of every inspection of the vehicle (4.28), the current inspection's first-listed ones marked. */
    /** The vehicle's notes, newest first. */
    var notes by mutableStateOf<List<VehicleNote>>(emptyList())
        private set

    /** What is typed in the "Add note" box. */
    var noteText by mutableStateOf("")

    /** Set while a note is being edited, with the text in the edit box. */
    var noteToEdit by mutableStateOf<VehicleNote?>(null)
    var editText by mutableStateOf("")
    var editError by mutableStateOf<String?>(null)

    fun startEdit(note: VehicleNote) {
        editText = note.text
        editError = null
        noteToEdit = note
    }

    fun saveEdit() {
        val note = noteToEdit ?: return
        val typed = editText
        viewModelScope.launch {
            when (val result = io { container.repository().editVehicleNote(note.id, typed) }) {
                is Ok -> {
                    noteToEdit = null
                    notes = io { container.repository().notesForVehicle(vehicleId) }
                }
                is Refused -> editError = Messages.forCode(result.code, result.detail)
            }
        }
    }

    /** Set while the "Delete this note?" question is open. */
    var noteToDelete by mutableStateOf<VehicleNote?>(null)

    var dots by mutableStateOf<List<VehicleDot>>(emptyList())
        private set

    /** Set while the delete dialog is open: what the delete would remove (`countsForVehicle`). */
    var deleteCounts by mutableStateOf<VehicleCounts?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Inspection type names by id, for the rows (inspection types, stage 5). */
    var typeNames by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun load() {
        viewModelScope.launch {
            val loaded = io {
                val repository = container.repository()
                val list = repository.inspectionsForVehicle(vehicleId)
                // The current inspection is the first one listed (the newest); the others are older (4.28).
                val dots = list.flatMapIndexed { index, inspection ->
                    repository.findingsForInspection(inspection.id).mapNotNull { f ->
                        if (f.dotX != null && f.dotY != null && f.dotDrawing == container.drawing.id) VehicleDot(f.id, f.dotX, f.dotY, index == 0) else null
                    }
                }
                Triple(repository.vehicle(vehicleId), list, dots) to (repository.notesForVehicle(vehicleId) to repository.inspectionTypes().associate { it.id to it.name })
            }
            vehicle = loaded.first.first
            inspections = loaded.first.second
            dots = loaded.first.third
            notes = loaded.second.first
            typeNames = loaded.second.second
        }
    }

    /** Messages under the Work sheet block (stage 7 design 4.8): a link refused or nothing to paste, photos shared or none to share. */
    var sheetMessage by mutableStateOf<String?>(null)
        private set

    /** Paste link: [text] is what the clipboard held. Only an `https://` address is kept; nothing on the clipboard leaves the link as it was. */
    fun pasteLink(text: String?) {
        if (text.isNullOrBlank()) {
            sheetMessage = "Nothing to paste. Copy the link in OneDrive first."
            return
        }
        viewModelScope.launch {
            when (val result = io { container.repository().setPhotoLink(vehicleId, text) }) {
                is Ok -> sheetMessage = null
                is Refused -> sheetMessage = Messages.forCode(result.code, result.detail)
            }
            vehicle = io { container.repository().vehicle(vehicleId) }
        }
    }

    fun clearLink() {
        viewModelScope.launch {
            io { container.repository().setPhotoLink(vehicleId, null) }
            sheetMessage = null
            vehicle = io { container.repository().vehicle(vehicleId) }
        }
    }

    /**
     * Share photos to OneDrive (design 4.8): copies every photo of the newest inspection to `cache/share-photos/<reg>/` as `<reg> 01.jpg`, `<reg> 02.jpg`...
     * and sends them together straight to OneDrive (or to the share sheet when OneDrive is not on the phone). The folder is emptied first, so only this car's current photos are there.
     */
    fun sharePhotos(sharer: com.streamlinemyjob.inspect.export.FileSharer) {
        val v = vehicle ?: return
        viewModelScope.launch {
            val files = io { copyPhotos(v) }
            if (files.isEmpty()) {
                sheetMessage = "No photos to share yet."
            } else {
                // Straight into OneDrive when it is on the phone; otherwise the share sheet.
                val sent = sharer.sendTo(com.streamlinemyjob.inspect.export.AndroidFileSharer.ONEDRIVE, files, "image/jpeg") || sharer.shareAll(files, "image/jpeg") {}
                sheetMessage = if (sent) null else "No app could take the photos."
            }
        }
    }

    /** Copies the newest inspection's photos to `cache/share-photos/<reg>/` as `<reg> 01.jpg`...; the folder is emptied first. Blocks. */
    private fun copyPhotos(v: Vehicle): List<java.io.File> {
        val photos = container.repository().photosForNewestInspection(vehicleId)
        val dir = java.io.File(container.sharePhotosDir, v.regKey)
        dir.deleteRecursively()
        dir.mkdirs()
        return photos.mapIndexed { i, p ->
            java.io.File(dir, "${v.regKey} ${"%02d".format(i + 1)}.jpg").also { f ->
                container.photoFolder.open(p.relPath).use { input -> f.outputStream().use { input.copyTo(it) } }
            }
        }
    }

    /** What happened on the last "Save photos to folder", shown under the buttons (not an error). */
    var saveMessage by mutableStateOf<String?>(null)

    /** The name of the folder photos are saved to, or null before one is picked. */
    var saveFolderName by mutableStateOf<String?>(container.photoSaveFolder?.let { com.streamlinemyjob.inspect.photo.SafPhotoFolder.nameOf(it) })
        private set

    /**
     * The owner picked [picked] in the folder picker: keep access to it ([keep]), remember it, and save the photos there.
     * Null means the picker was closed with no folder; nothing changes.
     */
    fun folderPicked(picked: android.net.Uri?, keep: (android.net.Uri) -> Unit) {
        if (picked == null) return
        try {
            keep(picked)
        } catch (e: Exception) {
            saveMessage = null
            sheetMessage = "That folder can't be saved to. Pick another one."
            return
        }
        container.photoSaveFolder = picked.toString()
        saveFolderName = com.streamlinemyjob.inspect.photo.SafPhotoFolder.nameOf(picked.toString())
        savePhotos()
    }

    /**
     * Save photos to folder: copies the newest inspection's photos into `<picked folder>/<reg>/` as `<reg> 01.jpg`... Returns false when
     * no folder has been picked yet (the screen then opens the folder picker).
     */
    fun savePhotos(): Boolean {
        val v = vehicle ?: return true
        val folder = container.photoSaveFolder ?: return false
        viewModelScope.launch {
            val result = io {
                val files = copyPhotos(v)
                if (files.isEmpty()) -1
                else try {
                    com.streamlinemyjob.inspect.export.PhotoSaver.save(container.appResolver, android.net.Uri.parse(folder), v.regKey, files)
                } catch (e: java.io.IOException) {
                    -2
                }
            }
            when (result) {
                -1 -> { saveMessage = null; sheetMessage = "No photos to save yet." }
                -2 -> { saveMessage = null; sheetMessage = "Couldn't save to that folder. Tap Change folder and pick it again." }
                else -> { sheetMessage = null; saveMessage = "Saved $result photo${if (result == 1) "" else "s"} to ${v.regKey} in $saveFolderName." }
            }
        }
        return true
    }

    fun addNote() {
        val typed = noteText
        viewModelScope.launch {
            when (val result = io { container.repository().addVehicleNote(vehicleId, typed) }) {
                is Ok -> {
                    noteText = ""
                    error = null
                    notes = io { container.repository().notesForVehicle(vehicleId) }
                }
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }

    fun deleteNote(note: VehicleNote) {
        noteToDelete = null
        viewModelScope.launch {
            io { container.repository().deleteVehicleNote(note.id) }
            notes = io { container.repository().notesForVehicle(vehicleId) }
        }
    }

    fun askDelete() {
        viewModelScope.launch { deleteCounts = io { container.repository().countsForVehicle(vehicleId) } }
    }

    fun cancelDelete() {
        deleteCounts = null
    }

    fun delete(deleted: () -> Unit) {
        viewModelScope.launch {
            val result = io { container.repository().deleteVehicle(vehicleId) }
            deleteCounts = null
            when (result) {
                is Ok -> deleted()
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }
}

/** A dot on the Vehicle screen's drawing: [current] when it is on the current inspection, else older (paler). */
class VehicleDot(val findingId: String, val x: Double, val y: Double, val current: Boolean)

/** "3 inspections", "1 finding". */
fun countOf(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

@Composable
fun VehicleScreen(
    container: AppContainer,
    vehicleId: String,
    edit: () -> Unit,
    deleted: () -> Unit,
    openInspection: (String) -> Unit,
    newInspection: () -> Unit,
) {
    val vm: VehicleViewModel = viewModel { VehicleViewModel(container, vehicleId) }
    LaunchedEffect(Unit) { vm.load() }
    // A note's Edit and Delete take the focus off the "Add a note" box first: otherwise, when their box closes, the focus comes back to that box and
    // the list scrolls up to it (about 200 px), moving the notes away from under the finger (ryan, 14 Dec 2026).
    val focusManager = LocalFocusManager.current
    val reg = vm.vehicle?.regDisplay ?: ""
    ScreenFrame(
        title = reg,
        titleContent = { Plate(reg) },
        actions = { IconAction(AppIcons.Edit, "Edit", edit, Modifier.testTag("vehicle-edit")) },
        menu = listOf(MenuItem("vehicle-delete", "Delete", destructive = true, onClick = vm::askDelete)),
        bottomAction = BottomAction("inspection-new", "New inspection", onClick = newInspection),
    ) {
        ErrorText(vm.error)
        if (vm.vehicle != null && vm.inspections.isEmpty()) Text("No inspections yet. Tap New inspection.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp).testTag("inspections-empty"))
        LazyColumn(Modifier.fillMaxWidth().testTag("vehicle-scroll")) {
            item(key = "overview") {
                CarDrawing(
                    container.drawing,
                    markers = vm.dots.map {
                        DrawingMarker("vehicle-dot:${it.findingId}", it.x, it.y, null, faded = !it.current, description = if (it.current) "current" else "older")
                    },
                )
            }
            items(vm.inspections, key = { it.id }) { inspection ->
                TapRow(onClick = { openInspection(inspection.id) }, modifier = Modifier.testTag("inspection-row:${inspection.id}")) {
                    Text(Dates.format(Dates.fromStored(inspection.date)), style = MaterialTheme.typography.titleMedium)
                    Text(Mileage.format(inspection.mileage), style = MaterialTheme.typography.bodyMedium)
                    vm.typeNames[inspection.typeId]?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("inspection-type:${inspection.id}")) }
                }
                HorizontalDivider()
            }
            item(key = "work-sheet") {
                val context = androidx.compose.ui.platform.LocalContext.current
                val sharer = androidx.compose.runtime.remember(context) { container.sharer(context) }
                androidx.compose.runtime.DisposableEffect(sharer) { onDispose { sharer.close() } }
                val link = vm.vehicle?.photoLink
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text("Work sheet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Photo link: " + (link ?: "none yet"),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp).testTag("vehicle-photo-link"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = { vm.pasteLink(clipboardText(container, context)) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("photo-link-paste"),
                        ) { Text("Paste link") }
                        if (link != null) TextButton(onClick = vm::clearLink, modifier = Modifier.heightIn(min = 48.dp).testTag("photo-link-clear")) { Text("Clear") }
                        androidx.compose.material3.OutlinedButton(
                            onClick = { vm.sharePhotos(sharer) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("photo-share"),
                        ) { Text("Share photos to OneDrive") }
                    }
                    // Save photos to folder (17 Dec): the phone's folder picker, where the owner picks their OneDrive folder once.
                    val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
                        vm.folderPicked(uri) {
                            context.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                        }
                    }
                    // The debug hook stands in for the system folder picker (the tests do not drive it); the test provider needs no kept access.
                    val pickFolder = {
                        val hook = container.folderPickOverride
                        if (hook != null) vm.folderPicked(hook()) {} else folderPicker.launch(null)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = { if (!vm.savePhotos()) pickFolder() },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("photo-save"),
                        ) { Text("Save photos to folder") }
                        if (vm.saveFolderName != null) TextButton(onClick = pickFolder, modifier = Modifier.heightIn(min = 48.dp).testTag("photo-save-change")) { Text("Change folder") }
                    }
                    vm.saveFolderName?.let { Text("Saves to: $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("photo-save-folder")) }
                    vm.saveMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("photo-save-message")) }
                    vm.sheetMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("vehicle-sheet-message")) }
                }
                HorizontalDivider()
            }
            item(key = "notes") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text("Notes", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = vm.noteText,
                        onValueChange = { vm.noteText = it },
                        label = { Text("Add a note about the car") },
                        supportingText = { Text("${CoreText.codePoints(vm.noteText)}/${Rules.NOTE_MAX}") },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("vehicle-note-input"),
                    )
                    Button(onClick = vm::addNote, enabled = vm.noteText.isNotBlank(), modifier = Modifier.testTag("vehicle-note-add")) { Text("Add note") }
                    if (vm.vehicle != null && vm.notes.isEmpty()) Text("No notes yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp).testTag("vehicle-notes-empty"))
                }
            }
            items(vm.notes, key = { "note:${it.id}" }) { note ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("vehicle-note:${note.id}")) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(noteStampText(note), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).testTag("vehicle-note-time:${note.id}"))
                        TextButton(onClick = { focusManager.clearFocus(); vm.startEdit(note) }, modifier = Modifier.testTag("vehicle-note-edit:${note.id}")) { Text("Edit") }
                        TextButton(onClick = { focusManager.clearFocus(); vm.noteToDelete = note }, modifier = Modifier.testTag("vehicle-note-delete:${note.id}")) { Text("Delete") }
                    }
                    Text(note.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("vehicle-note-text:${note.id}"))
                }
                HorizontalDivider()
            }
        }
    }
    vm.noteToEdit?.let {
        AlertDialog(
            onDismissRequest = { vm.noteToEdit = null },
            title = { Text("Edit note") },
            text = {
                Column {
                    OutlinedTextField(
                        value = vm.editText,
                        onValueChange = { vm.editText = it },
                        supportingText = { Text("${CoreText.codePoints(vm.editText)}/${Rules.NOTE_MAX}") },
                        modifier = Modifier.fillMaxWidth().testTag("note-edit-input"),
                    )
                    ErrorText(vm.editError)
                }
            },
            confirmButton = { TextButton(onClick = vm::saveEdit, enabled = vm.editText.isNotBlank(), modifier = Modifier.testTag("note-edit-save")) { Text("Save") } },
            dismissButton = { TextButton(onClick = { vm.noteToEdit = null }, modifier = Modifier.testTag("note-edit-cancel")) { Text("Cancel") } },
        )
    }
    vm.noteToDelete?.let { note ->
        AlertDialog(
            onDismissRequest = { vm.noteToDelete = null },
            title = { Text("Delete this note?") },
            text = { Text(note.text, modifier = Modifier.testTag("note-delete-text")) },
            confirmButton = { TextButton(onClick = { vm.deleteNote(note) }, modifier = Modifier.testTag("note-confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { vm.noteToDelete = null }, modifier = Modifier.testTag("note-cancel")) { Text("Cancel") } },
        )
    }
    vm.deleteCounts?.let { counts ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(DeleteText.VEHICLE_TITLE) },
            text = { Text(DeleteText.vehicleBody(counts.inspections, counts.findings, counts.photos), modifier = Modifier.testTag("delete-text")) },
            confirmButton = { TextButton(onClick = { vm.delete(deleted) }, modifier = Modifier.testTag("confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}

/** "01/12/2026 16:42", or "Updated 01/12/2026 17:05" for a note that was edited. */
fun noteStampText(note: VehicleNote, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
    if (note.updatedAt != null) "Updated ${noteStamp(note.updatedAt, zone)}" else noteStamp(note.createdAt, zone)

private val NOTE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")

/** "01/12/2026 16:42": when a vehicle note was added, in the phone's time zone, shown the way the app shows dates. */
fun noteStamp(millis: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone).format(NOTE_STAMP)
