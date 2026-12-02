package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.ui.theme.Plate
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import kotlinx.coroutines.launch

/** Vehicle (4.16): reg, Edit, Delete with counts, inspections (date, mileage), "New inspection". */
class VehicleViewModel(private val container: AppContainer, private val vehicleId: String) : ViewModel() {
    var vehicle by mutableStateOf<Vehicle?>(null)
        private set
    var inspections by mutableStateOf<List<Inspection>>(emptyList())
        private set

    /** Every dot of every inspection of the vehicle (4.28), the current inspection's first-listed ones marked. */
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
                Triple(repository.vehicle(vehicleId), list, dots) to repository.inspectionTypes().associate { it.id to it.name }
            }
            typeNames = loaded.second
            vehicle = loaded.first.first
            inspections = loaded.first.second
            dots = loaded.first.third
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
        LazyColumn(Modifier.fillMaxWidth()) {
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
        }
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
