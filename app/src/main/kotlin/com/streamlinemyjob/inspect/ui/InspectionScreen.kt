package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.ui.theme.Plate
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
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
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.FastTab
import com.streamlinemyjob.inspect.core.FindingText
import com.streamlinemyjob.inspect.core.Mileage
import com.streamlinemyjob.inspect.core.DeleteText
import com.streamlinemyjob.inspect.data.InspectionCounts
import com.streamlinemyjob.inspect.data.Dot
import com.streamlinemyjob.inspect.data.Inspection
import com.streamlinemyjob.inspect.data.TapResult
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.ResolvedFinding
import kotlinx.coroutines.launch

/** Inspection (4.16): date, mileage, Edit, Delete, its findings in the 4.17 format and "Add finding". */
class InspectionViewModel(private val container: AppContainer, private val inspectionId: String) : ViewModel() {
    var inspection by mutableStateOf<Inspection?>(null)
        private set
    /** The name of the inspection's type, or null when none was chosen (stage 5). */
    var typeName by mutableStateOf<String?>(null)
        private set
    var reg by mutableStateOf("")
        private set
    var findings by mutableStateOf<List<ResolvedFinding>>(emptyList())
        private set

    /** Photos per finding, for the findings that have any (4.7, C9). */
    var photoCounts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    /** The steps recorded as checked with nothing found, and the steps with a finding (fast mode, stage 6 design 4.8). */
    var stepsChecked by mutableStateOf<Set<FastStep>>(emptySet())
        private set
    var stepsWithFindings by mutableStateOf<Set<FastStep>>(emptySet())
        private set

    /** The tab "Add findings" opens: the first step with no tick (4.8). */
    val firstUnticked: FastTab get() = FastMode.firstUntickedTab(FastMode.tabTicks(stepsWithFindings, stepsChecked))
    var confirmingDelete by mutableStateOf(false)
        private set

    /** What the delete would remove, read when the dialog opens (4.7, C8). */
    var deleteCounts by mutableStateOf(InspectionCounts(0, 0))
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** What the last tap on the overview drawing did (4.28): a tap on no part shows the missed-tap warning. */
    var status by mutableStateOf<DrawingStatus>(DrawingStatus.None)
        private set
    private var misses = 0

    /**
     * A tap on the overview drawing at ([unitsX], [unitsY]) drawing units (4.28): a part linked to an offered area starts
     * a new finding with that dot and area ([startFinding]); any other tap shows what it did and starts nothing.
     */
    fun tapDrawing(unitsX: Double, unitsY: Double, startFinding: (Dot) -> Unit, openFast: (FastTab) -> Unit = {}, addDamage: (FastTab, FastStep, String, Boolean) -> Unit = { _, _, _, _ -> }) {
        val drawing = container.drawing
        val fx = unitsX / drawing.width
        val fy = unitsY / drawing.height
        viewModelScope.launch {
            val (tap, label) = io {
                val repository = container.repository()
                val tap = repository.resolveTap(fx, fy)
                tap to (tap as? TapResult.Removed)?.let { repository.areaLabel(it.valueId) }
            }
            when (tap) {
                is TapResult.Picked -> {
                    status = DrawingStatus.None
                    if (container.classicAddFinding) {
                        startFinding(Dot(fx, fy))
                    } else {
                        // 4.8: fast mode opens on the step the part's list is on; a part on no step does nothing, and no dot is placed.
                        val step = io { container.repository().fastStepOfValue(tap.valueId) }
                        // Ryan 14 Dec: the tap also starts a damage finding on the tapped part, so the part is not picked again.
                        val tab = FastTab.entries.firstOrNull { it.step == step }
                        if (step != null && tab != null) {
                            val ready = io { container.photoFolder.isReady() }
                            addDamage(tab, step, tap.valueId, ready)
                        }
                    }
                }
                is TapResult.NotLinked -> status = DrawingStatus.NotLinked(DrawingTexts.NOT_LINKED_INSPECTION)
                is TapResult.Removed -> status = DrawingStatus.Removed(DrawingTexts.removedInspection(label ?: ""))
                TapResult.Outside -> status = DrawingStatus.Missed(++misses)
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            val loaded = io {
                val repository = container.repository()
                val i = repository.inspection(inspectionId)
                Triple(i, i?.let { repository.vehicle(it.vehicleId)?.regDisplay } ?: "", repository.resolvedFindingsForInspection(inspectionId)) to
                    repository.photoCountsForInspection(inspectionId)
            }
            val (checked, withFindings) = io {
                val repository = container.repository()
                repository.checkedSteps(inspectionId) to repository.fastStepsOfFindings(inspectionId).values.filterNotNull().toSet()
            }
            stepsChecked = checked
            stepsWithFindings = withFindings
            typeName = io { container.repository().inspectionTypeName(loaded.first.first?.typeId) }
            inspection = loaded.first.first
            reg = loaded.first.second
            findings = loaded.first.third
            photoCounts = loaded.second
        }
    }

    fun askDelete() {
        viewModelScope.launch {
            deleteCounts = io { container.repository().countsForInspection(inspectionId) }
            confirmingDelete = true
        }
    }

    fun cancelDelete() {
        confirmingDelete = false
    }

    fun delete(deleted: () -> Unit) {
        viewModelScope.launch {
            val result = io { container.repository().deleteInspection(inspectionId) }
            confirmingDelete = false
            when (result) {
                is Ok -> deleted()
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }
}

@Composable
fun InspectionScreen(
    container: AppContainer,
    inspectionId: String,
    edit: (vehicleId: String) -> Unit,
    deleted: () -> Unit,
    addFinding: () -> Unit,
    openFinding: (findingId: String) -> Unit,
    addFindingAt: (Dot) -> Unit,
    openFast: (FastTab) -> Unit = {},
    addDamageAt: (FastTab, FastStep, String, Boolean) -> Unit = { _, _, _, _ -> },
) {
    val vm: InspectionViewModel = viewModel { InspectionViewModel(container, inspectionId) }
    LaunchedEffect(Unit) { vm.load() }
    val inspection = vm.inspection
    ScreenFrame(
        title = vm.reg,
        titleContent = { Plate(vm.reg) },
        actions = { IconAction(AppIcons.Edit, "Edit", { inspection?.let { edit(it.vehicleId) } }, Modifier.testTag("inspection-edit")) },
        menu = listOf(MenuItem("inspection-delete", "Delete", destructive = true, onClick = vm::askDelete)),
        bottomAction = if (container.classicAddFinding) {
            BottomAction("finding-add", "Add finding", onClick = addFinding)
        } else {
            BottomAction("finding-add", "Add findings", onClick = { openFast(vm.firstUnticked) })
        },
    ) {
        ErrorText(vm.error)
        if (inspection != null) {
            Text(Dates.format(Dates.fromStored(inspection.date)), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
            Text(Mileage.format(inspection.mileage), style = MaterialTheme.typography.bodyLarge)
            FastMode.nothingFoundLines(vm.stepsChecked).forEach { (step, text) ->
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("nothing-found:${step.code}"))
            }
            vm.typeName?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("inspection-type")) }
            if (vm.findings.isEmpty()) Text(if (container.classicAddFinding) "No findings yet. Tap the car or Add finding." else "No findings yet. Tap the car or Add findings.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp).testTag("findings-empty"))
            LazyColumn(Modifier.fillMaxWidth()) {
                item(key = "overview") {
                    val markers = vm.findings.mapIndexedNotNull { index, resolved ->
                        val f = resolved.finding
                        if (f.dotX != null && f.dotY != null && f.dotDrawing == container.drawing.id) {
                            DrawingMarker("finding-dot:${index + 1}", f.dotX, f.dotY, "${index + 1}", onClick = { openFinding(f.id) })
                        } else {
                            null
                        }
                    }
                    Column {
                        CarDrawing(container.drawing, markers = markers, onTap = { x, y -> vm.tapDrawing(x, y, addFindingAt, openFast, addDamageAt) })
                        DrawingStatusLine(vm.status)
                    }
                }
                itemsIndexed(vm.findings, key = { _, it -> it.finding.id }) { index, resolved ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openFinding(resolved.finding.id) }.padding(vertical = 12.dp)
                            .testTag("finding-row:${resolved.finding.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 12.dp))
                        Text(FindingText.of(resolved.view), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        // The camera mark and the photo count (4.7, C9); the drawings show no photo mark.
                        vm.photoCounts[resolved.finding.id]?.let {
                            Text("\uD83D\uDCF7 $it", modifier = Modifier.padding(start = 8.dp).testTag("finding-photos:${resolved.finding.id}"))
                        }
                        // The row's small dot icon (4.25, C23) when the finding has a dot.
                        if (resolved.finding.dotX != null) {
                            Box(Modifier.padding(start = 8.dp).size(12.dp).background(MaterialTheme.colorScheme.error, CircleShape).testTag("finding-dot:${resolved.finding.id}"))
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (vm.confirmingDelete) {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(DeleteText.INSPECTION_TITLE) },
            text = { Text(DeleteText.inspectionBody(vm.deleteCounts.findings, vm.deleteCounts.photos), modifier = Modifier.testTag("delete-text")) },
            confirmButton = { TextButton(onClick = { vm.delete(deleted) }, modifier = Modifier.testTag("confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}
