package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.streamlinemyjob.inspect.ui.theme.Plate
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.streamlinemyjob.inspect.core.DeleteText
import com.streamlinemyjob.inspect.data.VehicleCounts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.streamlinemyjob.inspect.core.Dates
import com.streamlinemyjob.inspect.core.Reg
import com.streamlinemyjob.inspect.data.Ok
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The reg boxes' keyboard (T11): capitals, no autocorrect, plain ASCII. */
val RegKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii)

/** One row of the Vehicles screen: the reg display and the latest inspection date, if any. */
data class VehicleRowItem(val id: String, val regDisplay: String, val latest: LocalDate?)

/** Vehicles (opened from the home menu's Cars button, stage 4 design 4.6): search (4.8), rows, "New vehicle", "Add <REG>" from the search. */
class VehiclesViewModel(private val container: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var rows by mutableStateOf<List<VehicleRowItem>>(emptyList())
        private set

    /** The reg display to offer as "Add <REG>": set when the search has no match and is a valid reg. */
    var addFromSearch by mutableStateOf<String?>(null)
        private set

    /** The query whose results [rows] and [addFromSearch] are; the home menu says "No car matches." only when it equals [query]. */
    var settledQuery by mutableStateOf<String?>(null)
        private set

    /** Ids of the cars ticked by holding a row; empty means the list is in its normal (tap to open) state. */
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Set while the "Delete N cars?" question is showing: what the deletion would remove. */
    var deleteCounts by mutableStateOf<VehicleCounts?>(null)
        private set

    val selecting: Boolean get() = selected.isNotEmpty()

    fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
    }

    fun clearSelection() {
        selected = emptySet()
    }

    fun askDelete() {
        val ids = selected
        viewModelScope.launch { deleteCounts = io { container.repository().countsForVehicles(ids) } }
    }

    fun cancelDelete() {
        deleteCounts = null
    }

    fun deleteSelected() {
        val ids = selected
        viewModelScope.launch {
            io { container.repository().deleteVehicles(ids) }
            deleteCounts = null
            selected = emptySet()
            load()
        }
    }

    private var loading: Job? = null

    fun search(text: String) {
        query = text
        load()
    }

    fun load() {
        val q = query
        loading?.cancel()
        loading = viewModelScope.launch {
            val found = io {
                val repository = container.repository()
                repository.searchVehicles(q).map { v ->
                    VehicleRowItem(v.id, v.regDisplay, repository.inspectionsForVehicle(v.id).firstOrNull()?.let { Dates.fromStored(it.date) })
                }
            }
            rows = found
            selected = selected.filter { id -> found.any { it.id == id } }.toSet()
            val reg = Reg.check(q)
            addFromSearch = if (found.isEmpty() && q.isNotBlank() && reg is Reg.Ok) reg.display else null
            settledQuery = q
        }
    }

    fun addFromSearch(opened: (String) -> Unit) {
        val q = query
        viewModelScope.launch {
            val result = io { container.repository().addVehicle(q) }
            if (result is Ok) opened(result.value) else load()
        }
    }
}

@Composable
fun VehiclesScreen(container: AppContainer, openVehicle: (String) -> Unit, newVehicle: () -> Unit) {
    val vm: VehiclesViewModel = viewModel { VehiclesViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    BackHandler(enabled = vm.selecting) { vm.clearSelection() }
    ScreenFrame(title = "Cars") {
        OutlinedTextField(
            value = vm.query,
            onValueChange = vm::search,
            label = { Text("Search regs") },
            singleLine = true,
            keyboardOptions = RegKeyboard,
            modifier = Modifier.fillMaxWidth().testTag("vehicle-search"),
        )
        if (vm.selecting) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    "${vm.selected.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).testTag("vehicle-selected-count"),
                )
                TextButton(onClick = vm::clearSelection, modifier = Modifier.testTag("vehicle-select-cancel")) { Text("Cancel") }
                TextButton(onClick = vm::askDelete, modifier = Modifier.testTag("vehicle-select-delete")) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        } else {
            Button(onClick = newVehicle, modifier = Modifier.padding(vertical = 8.dp).testTag("vehicle-new")) { Text("New car") }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            vm.addFromSearch?.let { reg ->
                item(key = "add-from-search") {
                    Text(
                        "Add $reg",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { vm.addFromSearch(openVehicle) }
                            .padding(vertical = 12.dp).testTag("vehicle-add-from-search"),
                    )
                }
            }
            if (vm.rows.isEmpty() && vm.settledQuery == "" && vm.addFromSearch == null) {
                item(key = "vehicles-empty") {
                    Text(
                        "No cars yet. Type a reg in the search to add one.",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(vertical = 16.dp).testTag("vehicles-empty"),
                    )
                }
            }
            items(vm.rows, key = { it.id }) { row ->
                val ticked = row.id in vm.selected
                TapRow(
                    onClick = { if (vm.selecting) vm.toggle(row.id) else openVehicle(row.id) },
                    onLongClick = { vm.toggle(row.id) },
                    modifier = Modifier
                        .then(if (ticked) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)) else Modifier)
                        .testTag("vehicle-row:${row.id}"),
                ) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (vm.selecting) {
                            Text(
                                if (ticked) "\u2611" else "\u2610",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(end = 12.dp).testTag(if (ticked) "vehicle-ticked:${row.id}" else "vehicle-unticked:${row.id}"),
                            )
                        }
                        Plate(row.regDisplay)
                        Text(
                            row.latest?.let { Dates.format(it) } ?: "No inspections",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
    vm.deleteCounts?.let { counts ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(DeleteText.vehiclesTitle(vm.selected.size)) },
            text = { Text(DeleteText.vehicleBody(counts.inspections, counts.findings, counts.photos), modifier = Modifier.testTag("delete-text")) },
            confirmButton = { TextButton(onClick = vm::deleteSelected, modifier = Modifier.testTag("confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}
