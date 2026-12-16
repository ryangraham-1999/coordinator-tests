package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.FastTab
import com.streamlinemyjob.inspect.core.FindingText
import com.streamlinemyjob.inspect.data.ResolvedFinding
import com.streamlinemyjob.inspect.ui.theme.Plate
import kotlinx.coroutines.launch

/**
 * What the fast mode screen shows (designs/stage-6-fast-mode.md 4.4): the inspection's findings by step, the nothing-found notes, and which
 * steps have anything to check. Read again every time the screen comes back (after a finding, or the mileage form).
 */
class FastModeViewModel(private val container: AppContainer, private val inspectionId: String) : ViewModel() {
    var reg by mutableStateOf("")
        private set
    var vehicleId by mutableStateOf<String?>(null)
        private set

    /** Every finding of the inspection in the inspection screen's order; a finding's number is its place here. */
    var findings by mutableStateOf<List<ResolvedFinding>>(emptyList())
        private set
    var stepOf by mutableStateOf<Map<String, FastStep?>>(emptyMap())
        private set
    var checked by mutableStateOf<Set<FastStep>>(emptySet())
        private set
    var photoCounts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /** Steps that have at least one area button; the others show "Nothing to check on this step". */
    var stepsWithButtons by mutableStateOf<Set<FastStep>>(emptySet())
        private set
    var loaded by mutableStateOf(false)
        private set

    /** The car's alloy finish (stage 7 design 4.8a), shown at the top of the Wheels tab. */
    var alloyFinish by mutableStateOf<com.streamlinemyjob.inspect.core.AlloyFinish?>(null)
        private set

    fun pickAlloyFinish(finish: com.streamlinemyjob.inspect.core.AlloyFinish?) {
        val id = vehicleId ?: return
        viewModelScope.launch {
            io { container.repository().setAlloyFinish(id, finish?.name) }
            alloyFinish = finish
        }
    }

    fun load() {
        viewModelScope.launch {
            val data = io {
                val r = container.repository()
                val inspection = r.inspection(inspectionId)
                val config = r.fastConfig()
                Loaded(
                    inspection?.vehicleId,
                    inspection?.let { r.vehicle(it.vehicleId)?.regDisplay } ?: "",
                    r.resolvedFindingsForInspection(inspectionId),
                    r.fastStepsOfFindings(inspectionId),
                    r.checkedSteps(inspectionId),
                    r.photoCountsForInspection(inspectionId),
                    FastStep.entries.filter { FastMode.areaOffer(it, config).buttons.isNotEmpty() }.toSet(),
                    com.streamlinemyjob.inspect.core.AlloyFinish.entries.firstOrNull { f -> f.name == inspection?.let { r.vehicle(it.vehicleId)?.alloyFinish } },
                )
            }
            vehicleId = data.vehicleId
            alloyFinish = data.alloyFinish
            reg = data.reg
            findings = data.findings
            stepOf = data.stepOf
            checked = data.checked
            photoCounts = data.photoCounts
            stepsWithButtons = data.stepsWithButtons
            loaded = true
        }
    }

    private class Loaded(
        val vehicleId: String?,
        val reg: String,
        val findings: List<ResolvedFinding>,
        val stepOf: Map<String, FastStep?>,
        val checked: Set<FastStep>,
        val photoCounts: Map<String, Int>,
        val stepsWithButtons: Set<FastStep>,
        val alloyFinish: com.streamlinemyjob.inspect.core.AlloyFinish?,
    )

    /** Steps with a finding in them (a finding belongs to the step its area's list is on). */
    val stepsWithFindings: Set<FastStep> get() = stepOf.values.filterNotNull().toSet()

    /** The Nothing found button: records the note. It only shows while the note is not there; saving a finding on the step takes the note off. */
    fun toggleChecked(step: FastStep, then: () -> Unit = {}) {
        val record = true
        viewModelScope.launch {
            io { container.repository().setStepChecked(inspectionId, step.code, record) }
            load()
            then()
        }
    }

    /** Opens Add finding: the folder is checked first (4.5). */
    fun addFinding(step: FastStep, go: (Boolean) -> Unit) {
        viewModelScope.launch { go(io { container.photoFolder.isReady() }) }
    }
}

/**
 * The fast mode screen (4.4): tabs Mileage, Interior, Wheels, Panels (a tick on each step that has a finding or a nothing-found note), and for
 * the shown step its findings, "Add finding", "Nothing found" and the bottom button "Next: <step>" ("Finish" on Panels). Back, Home and Finish leave
 * to the inspection screen. The Mileage tab opens the inspection form; Save there comes back to the same tab.
 */
@Composable
fun FastModeScreen(
    container: AppContainer,
    inspectionId: String,
    startTab: FastTab,
    editMileage: (vehicleId: String) -> Unit,
    addFinding: (step: FastStep, folderReady: Boolean) -> Unit,
    openFinding: (findingId: String) -> Unit,
    leave: () -> Unit,
) {
    val vm: FastModeViewModel = viewModel(key = "fast-mode-$inspectionId") { FastModeViewModel(container, inspectionId) }
    LaunchedEffect(Unit) { vm.load() }
    var stepName by rememberSaveable { mutableStateOf((startTab.step ?: FastStep.INTERIOR).code) }
    val step = FastStep.fromCode(stepName) ?: FastStep.INTERIOR
    val nextStep = FastStep.entries.getOrNull(step.ordinal + 1)
    val ticks = FastMode.tabTicks(vm.stepsWithFindings, vm.checked)

    ScreenFrame(
        title = vm.reg,
        titleContent = { Row(verticalAlignment = Alignment.CenterVertically) { Plate(vm.reg); Text("  ${step.label}", modifier = Modifier.testTag("fast-step-name")) } },
        modifier = Modifier.testTag("fast-mode"),
        onBack = leave,
        bottomAction = if (nextStep != null) {
            BottomAction("fast-next", "Next: ${nextStep.label}") { stepName = nextStep.code }
        } else {
            BottomAction("fast-finish", "Finish", onClick = leave)
        },
    ) {
        TabRow(selectedTabIndex = FastTab.entries.indexOfFirst { it.step == step }, modifier = Modifier.testTag("fast-tabs")) {
            for (tab in FastTab.entries) {
                val label = if (ticks[tab] == true) "✓ ${tab.label}" else tab.label
                Tab(
                    selected = tab.step == step,
                    onClick = {
                        val s = tab.step
                        if (s == null) vm.vehicleId?.let(editMileage) else stepName = s.code
                    },
                    modifier = Modifier.testTag("fast-tab:${tab.name}"),
                    text = { Text(label, modifier = Modifier.testTag("fast-tab-text:${tab.name}")) },
                )
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("fast-step:${step.code}")) {
            if (step == FastStep.WHEELS && vm.vehicleId != null) {
                Column(Modifier.padding(top = 8.dp).testTag("fast-alloy-finish")) { AlloyFinishRow(vm.alloyFinish, vm::pickAlloyFinish) }
            }
            val mine = vm.findings.withIndex().filter { vm.stepOf[it.value.finding.id] == step }
            for ((index, resolved) in mine) {
                Row(
                    Modifier.fillMaxWidth().clickable { openFinding(resolved.finding.id) }.padding(vertical = 12.dp).testTag("fast-finding-row:${resolved.finding.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 12.dp))
                    Text(FindingText.of(resolved.view), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    vm.photoCounts[resolved.finding.id]?.let { Text("📷 $it", modifier = Modifier.padding(start = 8.dp)) }
                }
                HorizontalDivider()
            }
            val recorded = step in vm.checked
            if (recorded) Text(FastMode.nothingFoundText(step), modifier = Modifier.padding(vertical = 12.dp).testTag("fast-nothing-line"))
            if (vm.loaded && step !in vm.stepsWithButtons) {
                Text(
                    "Nothing to check on this step. Turn on an area list for it in Settings > Fast mode.",
                    modifier = Modifier.padding(vertical = 12.dp).testTag("fast-no-lists"),
                )
            } else if (vm.loaded) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { vm.addFinding(step) { ready -> addFinding(step, ready) } },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("fast-add"),
                    ) { Text("Add finding") }
                    if (mine.isEmpty() && !recorded) {
                        OutlinedButton(
                            onClick = { vm.toggleChecked(step) { if (nextStep != null) stepName = nextStep.code else leave() } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("fast-nothing"),
                        ) { Text("Nothing found") }
                    }
                }
            }
        }
    }
}
