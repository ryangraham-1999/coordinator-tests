package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.AreaButton
import com.streamlinemyjob.inspect.core.FastConfig
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.FindingText
import com.streamlinemyjob.inspect.core.PanelsOffer
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import androidx.compose.material3.OutlinedTextField
import kotlinx.coroutines.launch

/**
 * What the Which part? screen reads (designs/stage-6-fast-mode.md 4.6): the step's area buttons (and greyed lists), for Panels the regions that can
 * be tapped, the first pending photo, and the same-area question when a picked part already has a finding.
 */
class FastPartViewModel(private val container: AppContainer, private val inspectionId: String, private val step: FastStep, private val session: String) : ViewModel() {
    var config by mutableStateOf<FastConfig?>(null)
        private set
    var panels by mutableStateOf<PanelsOffer?>(null)
        private set
    var photo by mutableStateOf<Bitmap?>(null)
        private set
    var bigPhoto by mutableStateOf<Bitmap?>(null)
        private set
    var sameAreaQuestion by mutableStateOf<String?>(null)
        private set
    private var pickedValue: String? = null

    fun load() {
        viewModelScope.launch {
            val data = io {
                val r = container.repository()
                val c = r.fastConfig()
                val first = container.pending.list(session).firstOrNull()
                Triple(c, if (step == FastStep.PANELS) FastMode.panelsOffer(c, r.regionLinks()) else null, first)
            }
            config = data.first
            panels = data.second
            data.third?.let { p ->
                photo = io { container.pending.thumbnail(p, 320) }
                bigPhoto = io { container.pending.thumbnail(p, 1600) }
            }
        }
    }

    /** A part was picked: on to [proceed] at once, unless the same-area warning (when switched on) finds a finding on it already. */
    fun pick(valueId: String, proceed: (String) -> Unit) {
        viewModelScope.launch {
            val existing = io { container.repository().sameAreaFinding(inspectionId, valueId) }
            if (existing == null) proceed(valueId) else {
                pickedValue = valueId
                sameAreaQuestion = FindingText.sameAreaQuestion(existing.view)
            }
        }
    }

    /**
     * "Other": [typed] becomes a new button in the first switched-on area list of this step (the list the Settings screen edits) and is picked at
     * once. A name already in that list (any case, spaces ignored) picks that value instead of making a second one; a removed one comes back.
     */
    var otherError by mutableStateOf<String?>(null)
        private set

    fun clearOtherError() { otherError = null }

    fun addOther(typed: String, done: () -> Unit, proceed: (String) -> Unit) {
        val c = config ?: return
        val list = FastMode.areaOffer(step, c).buttons.firstOrNull()?.list ?: return
        viewModelScope.launch {
            val r = io { container.repository().addValue(list.id, typed) }
            val id = when (r) {
                is Ok -> r.value
                is Refused -> if (r.code == com.streamlinemyjob.inspect.core.Codes.NAME_TAKEN) r.detail else null
            }
            if (id == null) { otherError = Messages.forCode((r as Refused).code, r.detail, typed.trim()); return@launch }
            otherError = null
            done()
            pick(id, proceed)
        }
    }

    fun addAnother(proceed: (String) -> Unit) {
        val v = pickedValue ?: return
        sameAreaQuestion = null
        pickedValue = null
        proceed(v)
    }

    fun change() {
        sameAreaQuestion = null
        pickedValue = null
    }

    fun discard(after: () -> Unit) {
        viewModelScope.launch {
            io { container.pending.deleteSession(session) }
            after()
        }
    }
}

/** "Step n of 4" as four dots (the first n filled) above the written step (4.6). */
@Composable
fun StepDots(n: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("fast-dots")) {
        for (i in 1..FastMode.FINDING_STEP_COUNT) {
            Spacer(
                Modifier.size(10.dp).background(if (i <= n) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        }
    }
}

/**
 * The Which part? step (4.6, finding step 2 of 4): the first pending photo (tap to see it large), the dots, the question, and big buttons. Interior
 * and Wheels show the step's area buttons two to a row (Wheels 76 dp tall, the rest 56 dp), lists switched off greyed below; Panels shows the whole
 * car drawing with only the tappable regions live, and the buttons no region reaches under "Not on the drawing". A pick goes on at once to [picked]
 * unless the same-area warning asks first. Back goes to the Photo step; the home icon asks to discard the finding.
 */
@Composable
fun FastPartScreen(container: AppContainer, inspectionId: String, step: FastStep, session: String, back: () -> Unit, picked: (String) -> Unit) {
    val vm: FastPartViewModel = viewModel(key = "fast-part-$session") { FastPartViewModel(container, inspectionId, step, session) }
    LaunchedEffect(Unit) { vm.load() }
    val nav = LocalNav.current
    var asking by remember { mutableStateOf(false) }
    var showBig by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    val home: () -> Unit = {
        vm.discard {
            if (nav != null && !nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) { popUpTo(0) }
        }
    }
    BackHandler(enabled = true) { back() }
    val rowHeight = if (step == FastStep.WHEELS) 76.dp else 56.dp

    @Composable
    fun PartButtons(buttons: List<AreaButton>, tagPrefix: String, enabled: Boolean) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in buttons.chunked(2)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (b in row) {
                        val mod = Modifier.weight(1f).heightIn(min = rowHeight).testTag("$tagPrefix${b.value.id}")
                        if (enabled) Button(onClick = { vm.pick(b.value.id, picked) }, modifier = mod) { Text(b.value.name) }
                        else OutlinedButton(onClick = {}, enabled = false, modifier = mod) { Text(b.value.name) }
                    }
                    // A lone last button takes the whole row (the Spare under the four wheels).
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    val scrollState = rememberScrollState()
    ScreenFrame(
        title = step.label,
        modifier = Modifier.testTag("fast-part"),
        onBack = back,
        onHome = { asking = true },
        scroll = scrollState,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(scrollState)) {
        vm.photo?.let { bmp ->
            Image(
                bmp.asImageBitmap(), contentDescription = "First photo of this finding",
                modifier = Modifier.heightIn(max = 120.dp).clickable { showBig = true }.testTag("fast-part-photo"),
            )
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StepDots(2)
            Text(FastMode.findingStepText(2), modifier = Modifier.testTag("fast-step-text"))
        }
        Text("Which part?", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 12.dp).testTag("fast-question"))
        val config = vm.config
        if (config != null) {
            if (step == FastStep.PANELS) {
                val offer = vm.panels
                if (offer != null) {
                    val greyed = remember(offer) { container.drawing.regions.map { it.id }.filter { it !in offer.tappable }.toSet() }
                    CarDrawing(
                        container.drawing, greyedRegions = greyed,
                        onTap = { x, y -> FastMode.panelsTap(container.drawing, offer, x, y)?.let { vm.pick(it, picked) } },
                    )
                    if (offer.offDrawing.isNotEmpty()) {
                        Text("Not on the drawing", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).testTag("fast-off-drawing"))
                        PartButtons(offer.offDrawing, "part:", true)
                    }
                }
            } else {
                val offer = FastMode.areaOffer(step, config)
                PartButtons(offer.buttons, "part:", true)
                if (offer.buttons.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { typing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = rowHeight).testTag("part-other")) { Text("Other") }
                }
                for (g in offer.switchedOff) {
                    Text(g.heading, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).testTag("fast-switched-off:${g.list.id}"))
                    PartButtons(g.values.map { AreaButton(g.list, it) }, "part-off:", false)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
    }

    if (typing) {
        AlertDialog(
            onDismissRequest = { typing = false; vm.clearOtherError() },
            title = { Text("Other part", modifier = Modifier.testTag("part-other-dialog")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = typed, onValueChange = { typed = it; vm.clearOtherError() }, singleLine = true,
                        label = { Text("Part not listed") }, modifier = Modifier.fillMaxWidth().testTag("part-other-text"),
                    )
                    vm.otherError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("part-other-error")) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.addOther(typed, done = { typing = false; typed = "" }, proceed = picked) },
                    enabled = typed.isNotBlank(), modifier = Modifier.testTag("part-other-save"),
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { typing = false; vm.clearOtherError() }, modifier = Modifier.testTag("part-other-cancel")) { Text("Cancel") } },
        )
    }
    if (showBig) {
        AlertDialog(
            onDismissRequest = { showBig = false },
            text = { vm.bigPhoto?.let { Image(it.asImageBitmap(), contentDescription = "First photo, large", modifier = Modifier.fillMaxWidth().testTag("fast-part-photo-large")) } },
            confirmButton = { TextButton(onClick = { showBig = false }, modifier = Modifier.testTag("fast-part-photo-close")) { Text("Close") } },
        )
    }
    vm.sameAreaQuestion?.let { text ->
        AlertDialog(
            onDismissRequest = vm::change,
            modifier = Modifier.testTag("warning-dialog"),
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { vm.addAnother(picked) }, modifier = Modifier.testTag("confirm")) { Text("Add another") } },
            dismissButton = { TextButton(onClick = vm::change, modifier = Modifier.testTag("cancel")) { Text("Change") } },
        )
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Discard this finding and its photos?", modifier = Modifier.testTag("fast-discard-dialog")) },
            confirmButton = { TextButton(onClick = { asking = false; home() }, modifier = Modifier.testTag("fast-discard")) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { asking = false }, modifier = Modifier.testTag("fast-keep")) { Text("Keep going") } },
        )
    }
}

/**
 * The finding's steps, one after another inside the route `fast-finding/{inspectionId}/{step}` (4.5, 4.6). The session of pending photos and where
 * the owner has got to are saved with the screen. Build step f adds Damage and Fix after Which part?; until then a pick shows a placeholder.
 */
@Composable
fun FastFindingScreen(container: AppContainer, inspectionId: String, step: FastStep, leave: () -> Unit) {
    val session = rememberSaveable { container.pending.newSession() }
    var stage by rememberSaveable { mutableStateOf(0) }
    var area by rememberSaveable { mutableStateOf<String?>(null) }
    when (stage) {
        0 -> FastPhotoScreen(container, step, next = { stage = 1 }, leave = leave, session = session)
        1 -> FastPartScreen(container, inspectionId, step, session, back = { stage = 0 }, picked = { area = it; stage = 2 })
        else -> {
            BackHandler(enabled = true) { stage = 1 }
            ScreenFrame(title = step.label, modifier = Modifier.testTag("fast-damage-pending"), onBack = { stage = 1 }) {
                Text(FastMode.findingStepText(3), modifier = Modifier.testTag("fast-step-text"))
                Text("Picked: ${area ?: ""}. Damage and Fix are built in the next steps.", modifier = Modifier.testTag("fast-picked"))
            }
        }
    }
}
