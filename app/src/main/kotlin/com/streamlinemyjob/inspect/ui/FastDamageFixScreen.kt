package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.FastConfig
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.Rules
import com.streamlinemyjob.inspect.core.Text as CoreText
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reads what the Damage and Fix screens show (design 4.6) and does Save (4.5, 4.6): the finding is added first, then each pending photo is
 * encoded, stamped (the stamp now has the damage) and added in the order taken, its pending file deleted once stored. A photo that fails stops
 * the loop: the finding and the photos already stored stay, the rest stay pending, [error] shows and Save becomes Try again.
 */
class FastSaveViewModel(
    private val container: AppContainer, private val inspectionId: String, private val step: FastStep, private val session: String,
) : ViewModel() {
    var config by mutableStateOf<FastConfig?>(null)
        private set
    var photo by mutableStateOf<Bitmap?>(null)
        private set
    var bigPhoto by mutableStateOf<Bitmap?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    private var savedFindingId by mutableStateOf<String?>(null)

    /** True only after a photo failed to store (the finding is stored): the button reads Try again. Cleared as soon as a retry starts. */
    var photoFailed by mutableStateOf(false)
        private set

    fun load() {
        viewModelScope.launch {
            val data = io { container.repository().fastConfig() to container.pending.list(session).firstOrNull() }
            config = data.first
            data.second?.let { p ->
                photo = io { container.pending.thumbnail(p, 320) }
                bigPhoto = io { container.pending.thumbnail(p, 1600) }
            }
        }
    }

    fun discard(after: () -> Unit) {
        viewModelScope.launch {
            io { container.pending.deleteSession(session) }
            after()
        }
    }

    fun save(area: String, damage: String?, action: ActionChoice, note: String, done: () -> Unit) {
        if (saving) return
        saving = true
        photoFailed = false
        error = null
        viewModelScope.launch {
            var id = savedFindingId
            if (id == null) {
                // The same-area question was already asked on Which part? (an "Add another" answer), so it is confirmed here.
                when (val r = io { container.repository().addFinding(inspectionId, area, damage, action, note, true) }) {
                    is Ok -> { id = r.value; savedFindingId = id }
                    is Refused -> {
                        error = Messages.forCode(r.code, r.detail)
                        saving = false
                        return@launch
                    }
                }
            }
            val failure = withContext(Dispatchers.Default) { storePhotos(id) }
            saving = false
            if (failure != null) {
                photoFailed = true
                error = Messages.forCode(failure.code, failure.detail)
            } else {
                io { container.pending.deleteSession(session) }
                done()
            }
        }
    }

    private fun storePhotos(findingId: String): Refused? {
        val repository = container.repository()
        for (p in container.pending.list(session)) {
            val shot = container.pending.load(p) ?: return Refused(com.streamlinemyjob.inspect.data.RepoCodes.PHOTO_BAD, "unreadable pending photo")
            try {
                val stamp = repository.stampInfo(findingId) ?: return Refused(com.streamlinemyjob.inspect.data.RepoCodes.NOT_FOUND, findingId)
                when (val encoded = PhotoEncoder.encode(shot.bitmap, shot.rotationDegrees, stamp)) {
                    is PhotoEncoder.Encoded -> {
                        val result = repository.addPhoto(
                            findingId, encoded.bytes, encoded.width, encoded.height, encoded.quality, encoded.reduced,
                            encoded.stampEndPx, encoded.stampFontPx,
                        )
                        if (result is Refused) return result
                    }
                    is PhotoEncoder.TooBig -> return Refused(encoded.code)
                }
            } finally {
                shot.bitmap.recycle()
            }
            container.pending.delete(p)
        }
        return null
    }
}

/** The shared top of the Damage and Fix screens: the first pending photo (tap for large), dots, step text and the question. */
@Composable
private fun FastFindingHeader(vm: FastSaveViewModel, n: Int, question: String) {
    var showBig by remember { mutableStateOf(false) }
    vm.photo?.let { bmp ->
        Image(
            bmp.asImageBitmap(), contentDescription = "First photo of this finding",
            modifier = Modifier.heightIn(max = 120.dp).clickable { showBig = true }.testTag("fast-part-photo"),
        )
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        StepDots(n)
        Text(FastMode.findingStepText(n), modifier = Modifier.testTag("fast-step-text"))
    }
    Text(question, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 12.dp).testTag("fast-question"))
    if (showBig) {
        AlertDialog(
            onDismissRequest = { showBig = false },
            text = { vm.bigPhoto?.let { Image(it.asImageBitmap(), contentDescription = "First photo, large", modifier = Modifier.fillMaxWidth().testTag("fast-part-photo-large")) } },
            confirmButton = { TextButton(onClick = { showBig = false }, modifier = Modifier.testTag("fast-part-photo-close")) { Text("Close") } },
        )
    }
}

@Composable
private fun DiscardDialog(onDiscard: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text("Discard this finding and its photos?", modifier = Modifier.testTag("fast-discard-dialog")) },
        confirmButton = { TextButton(onClick = onDiscard, modifier = Modifier.testTag("fast-discard")) { Text("Discard") } },
        dismissButton = { TextButton(onClick = onKeep, modifier = Modifier.testTag("fast-keep")) { Text("Keep going") } },
    )
}

@Composable
private fun goHome(): () -> Unit {
    val nav = LocalNav.current
    return { if (nav != null && !nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) { popUpTo(0) } }
}

/**
 * The Damage step (4.6, finding step 3 of 4): the damage types that fit the step as big buttons, two to a row, and a Skip button. A tap, or Skip,
 * goes on at once to [picked] (null for Skip). Back goes to Which part?.
 */
@Composable
fun FastDamageScreen(container: AppContainer, inspectionId: String, step: FastStep, session: String, back: () -> Unit, picked: (String?) -> Unit) {
    val vm: FastSaveViewModel = viewModel(key = "fast-save-$session") { FastSaveViewModel(container, inspectionId, step, session) }
    LaunchedEffect(Unit) { vm.load() }
    var asking by remember { mutableStateOf(false) }
    val home = goHome()
    BackHandler(enabled = true) { back() }
    val scroll = rememberScrollState()
    ScreenFrame(title = step.label, modifier = Modifier.testTag("fast-damage"), onBack = back, onHome = { asking = true }, scroll = scroll) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
            FastFindingHeader(vm, 3, "What damage?")
            val config = vm.config
            if (config != null) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (row in FastMode.damageButtons(step, config).chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (b in row) {
                                Button(onClick = { picked(b.id) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("damage:${b.id}")) { Text(b.name) }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    OutlinedButton(onClick = { picked(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("fast-skip")) { Text("Skip") }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (asking) DiscardDialog(onDiscard = { asking = false; vm.discard(home) }, onKeep = { asking = false })
}

/**
 * The Fix step (4.6, finding step 4 of 4): "No action" then the fitting fixes as big buttons (a tap picks, a second tap clears; none picked saves
 * "Action not chosen yet"), the optional Note box, and Save. Save stores the finding and its photos and goes to [saved]. Back goes to Damage.
 */
@Composable
fun FastFixScreen(
    container: AppContainer, inspectionId: String, step: FastStep, session: String, area: String, damage: String?,
    back: () -> Unit, saved: () -> Unit,
) {
    val vm: FastSaveViewModel = viewModel(key = "fast-save-$session") { FastSaveViewModel(container, inspectionId, step, session) }
    LaunchedEffect(Unit) { vm.load() }
    var asking by remember { mutableStateOf(false) }
    // The choice: null = none picked, "" = No action, otherwise a fix value id.
    var picked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var note by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val home = goHome()
    BackHandler(enabled = true) { if (!vm.saving) back() }
    val scroll = rememberScrollState()
    ScreenFrame(
        title = step.label, modifier = Modifier.testTag("fast-fix"), onBack = back, onHome = { asking = true }, scroll = scroll,
        bottomAction = BottomAction("fast-save", FastMode.saveLabel(vm.saving, vm.photoFailed), enabled = !vm.saving) {
            val choice = when (picked) {
                null -> ActionChoice.NotChosen
                "" -> ActionChoice.NoAction
                else -> ActionChoice.Value(picked!!)
            }
            vm.save(area, damage, choice, note, saved)
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
            FastFindingHeader(vm, 4, "What fix?")
            val config = vm.config
            if (config != null) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (row in FastMode.fixButtons(step, config).chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (b in row) {
                                val key = b.valueId ?: ""
                                val mod = Modifier.weight(1f).heightIn(min = 56.dp).testTag(if (b.valueId == null) "fix:none" else "fix:${b.valueId}")
                                val toggle = { picked = if (picked == key) null else key }
                                if (picked == key) Button(onClick = toggle, modifier = mod) { Text(b.name) }
                                else OutlinedButton(onClick = toggle, modifier = mod) { Text(b.name) }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (optional)") },
                supportingText = { Text("${CoreText.codePoints(note)}/${Rules.NOTE_MAX}") },
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).testTag("note-input"),
            )
            ErrorText(vm.error)
            Spacer(Modifier.height(16.dp))
        }
    }
    if (asking) DiscardDialog(onDiscard = { asking = false; vm.discard(home) }, onKeep = { asking = false })
}
