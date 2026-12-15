package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.data.SettingsList
import com.streamlinemyjob.inspect.data.StorageFigures
import com.streamlinemyjob.inspect.photo.SafPhotoFolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Settings (4.16): every list with its number of active values, and "Add area list" (4.13). */
class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    var lists by mutableStateOf<List<SettingsList>>(emptyList())
        private set
    var newName by mutableStateOf("")
        private set

    /** True while the name box for a new area list is open (the "Add area list" button opens it). */
    var adding by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The photo folder's name (4.8), or null if none is picked yet. */
    var folderName by mutableStateOf<String?>(null)
        private set

    /** The storage report's figures (4.8), read from the folder each time Settings opens; null with no ready folder. */
    var figures by mutableStateOf<StorageFigures?>(null)
        private set

    /** Free space on the phone where the folder is, or null when the folder cannot say (4.8). */
    var freeBytes by mutableStateOf<Long?>(null)
        private set

    /** The "warn about a second finding on the same area" switch. */
    var warnSameArea by mutableStateOf(true)
        private set

    fun setWarn(on: Boolean) {
        warnSameArea = on
        viewModelScope.launch { io { container.repository().setWarnSameArea(on) } }
    }

    private var loading: Job? = null

    /**
     * Reads the lists. A newer read cancels an older one still running, so an old read that finishes
     * late can never replace what a newer read (after an add) showed.
     */
    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            lists = io { container.repository().settingsLists() }
            warnSameArea = io { container.repository().warnSameArea() }
            folderName = io { container.repository().photoFolder()?.let { SafPhotoFolder.nameOf(it) } }
            val report = io {
                val loaded = try { container.repository().storageFigures() } catch (e: java.io.IOException) { null }
                val free = if (loaded == null) null else try { container.freeBytes().takeIf { it != Long.MAX_VALUE } } catch (e: Exception) { null }
                loaded to free
            }
            figures = report.first
            freeBytes = report.second
        }
    }

    fun typeName(text: String) {
        newName = text
    }

    fun openAdd() {
        adding = true
        error = null
    }

    fun cancelAdd() {
        adding = false
        newName = ""
        error = null
    }

    fun addAreaList() {
        val typed = newName
        viewModelScope.launch {
            when (val result = io { container.repository().addAreaList(typed) }) {
                is Ok -> {
                    newName = ""
                    adding = false
                    error = null
                    load()
                }
                is Refused -> error = Messages.forCode(result.code, result.detail, typed.trim())
            }
        }
    }
}

@Composable
private fun SectionHeading(id: String, text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).testTag("settings-section:$id"),
    )
}

@Composable
fun SettingsScreen(container: AppContainer, openList: (String) -> Unit, openRegionLinks: () -> Unit, openPhotoFolder: () -> Unit = {}, openWhoDoesWhat: () -> Unit = {}, openTheme: () -> Unit = {}, openBackup: () -> Unit = {}, openInspectionTypes: () -> Unit = {}, openFastMode: () -> Unit = {}, openWorkSheet: () -> Unit = {}) {
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    ScreenFrame(title = "Settings") {
        // Sections (T8): Look, Lists, Car drawing, People, Photos, Backup. One scrolling list, so every row is reached with `settings-scroll`.
        LazyColumn(Modifier.fillMaxWidth().testTag("settings-scroll")) {
            item(key = "section-look") { SectionHeading("look", "Look") }
            item(key = "theme") {
                TapRow(onClick = openTheme, modifier = Modifier.testTag("open-theme")) {
                    Text("Theme", style = MaterialTheme.typography.titleMedium)
                    Text("Logo, company name, colours, light or dark", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "section-findings") { SectionHeading("findings", "Findings") }
            item(key = "warn-same-area") {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Warn about a second finding on the same area", style = MaterialTheme.typography.titleMedium)
                        Text("When off, Save just adds it without asking", style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(checked = vm.warnSameArea, onCheckedChange = vm::setWarn, modifier = Modifier.testTag("warn-same-area"))
                }
                HorizontalDivider()
            }
            item(key = "section-lists") { SectionHeading("lists", "Lists") }
            items(vm.lists, key = { it.id }) { list ->
                TapRow(onClick = { openList(list.id) }, modifier = Modifier.testTag("list-row:${list.id}")) {
                    Text(markedName(list.name, list.removed), style = MaterialTheme.typography.titleMedium)
                    Text("${list.activeValues} values", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "inspection-types") {
                TapRow(onClick = openInspectionTypes, modifier = Modifier.testTag("open-inspection-types")) {
                    Text("Inspection types", style = MaterialTheme.typography.titleMedium)
                    Text("Part exchange, Motability and any you add", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "fast-mode") {
                TapRow(onClick = openFastMode, modifier = Modifier.testTag("open-fast-mode")) {
                    Text("Fast mode", style = MaterialTheme.typography.titleMedium)
                    Text("Which lists, damage types and fixes each step offers", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "work-sheet") {
                TapRow(onClick = openWorkSheet, modifier = Modifier.testTag("open-work-sheet-settings")) {
                    Text("Work sheet export", style = MaterialTheme.typography.titleMedium)
                    Text("Which damage types go in Powerpolish or Touch In, and which lists are alloys", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "area-list-add") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    if (vm.adding) {
                        OutlinedTextField(
                            value = vm.newName,
                            onValueChange = vm::typeName,
                            label = { Text("New area list") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("area-list-add-input"),
                        )
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = vm::cancelAdd, modifier = Modifier.heightIn(min = 48.dp).testTag("area-list-add-cancel")) { Text("Cancel") }
                            Button(onClick = vm::addAreaList, modifier = Modifier.heightIn(min = 48.dp).padding(start = 8.dp).testTag("area-list-add-save")) { Text("Add") }
                        }
                    } else {
                        Button(onClick = vm::openAdd, modifier = Modifier.heightIn(min = 48.dp).testTag("area-list-add")) { Text("Add area list") }
                    }
                    ErrorText(vm.error)
                }
            }
            item(key = "section-drawing") { SectionHeading("drawing", "Car drawing") }
            item(key = "car-drawing") {
                TapRow(onClick = openRegionLinks, modifier = Modifier.testTag("open-region-links")) {
                    Text("Car drawing", style = MaterialTheme.typography.titleMedium)
                    Text("Which area each part of the car picks", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "section-people") { SectionHeading("people", "People") }
            item(key = "who-does-what") {
                TapRow(onClick = openWhoDoesWhat, modifier = Modifier.testTag("open-who-does-what")) {
                    Text("Who does what", style = MaterialTheme.typography.titleMedium)
                    Text("Which people do each job", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            item(key = "section-photos") { SectionHeading("photos", "Photos") }
            item(key = "storage-report") {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("storage-report"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(vm.folderName ?: "No photo folder picked yet", modifier = Modifier.testTag("storage-folder"))
                        vm.figures?.let { f ->
                            Text(Photos.storagePhotosText(f.knownFiles, f.knownBytes), modifier = Modifier.testTag("storage-photos"))
                            if (f.missing > 0) Text(Photos.storageMissingText(f.missing), modifier = Modifier.testTag("storage-missing"))
                            if (f.unknown > 0) Text(Photos.storageUnknownText(f.unknown), modifier = Modifier.testTag("storage-unknown"))
                            vm.freeBytes?.let { Text(Photos.storageFreeText(it), modifier = Modifier.testTag("storage-free")) }
                            if (f.reduced > 0) Text(Photos.storageReducedText(f.reduced), modifier = Modifier.testTag("storage-reduced"))
                        }
                    }
                    TextButton(onClick = openPhotoFolder, modifier = Modifier.heightIn(min = 48.dp).testTag("storage-folder-change")) {
                        Text(if (vm.folderName == null) "Pick folder" else "Change")
                    }
                }
                HorizontalDivider()
            }
            item(key = "section-backup") { SectionHeading("backup", "Backup") }
            item(key = "backup") {
                TapRow(onClick = openBackup, modifier = Modifier.testTag("open-backup")) {
                    Text("Backup", style = MaterialTheme.typography.titleMedium)
                    Text("Keep a copy of your records that stays if the app is uninstalled, and restore it", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
        }
    }
}
