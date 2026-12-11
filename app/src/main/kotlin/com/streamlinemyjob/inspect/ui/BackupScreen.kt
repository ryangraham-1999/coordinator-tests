package com.streamlinemyjob.inspect.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.photo.SafPhotoFolder
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The backup screen (route `backup`; owner's request, 1 Dec 2026): turn the backup copy on or off, and restore from a copy. */
class BackupViewModel(private val container: AppContainer) : ViewModel() {
    /** The backup folder's name, or null while the backup is off. */
    var folderName by mutableStateOf<String?>(null)
        private set

    /** The photo folder's tree URI string, offered as the backup folder; null if none is picked. */
    var photoFolderUri by mutableStateOf<String?>(null)
        private set

    var lastSaved by mutableStateOf<Long?>(null)
        private set
    var lastFailed by mutableStateOf(false)
        private set

    /** How many cars are in the app now (a restore with cars asks first). */
    var vehicles by mutableStateOf(0)
        private set

    /** The result of the last restore, shown under its button. */
    var restored by mutableStateOf<String?>(null)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** True while a copy or a restore runs. */
    var busy by mutableStateOf(false)
        private set

    fun load() {
        viewModelScope.launch {
            val read = io {
                val repo = container.repository()
                Triple(repo.backupFolder()?.let { SafPhotoFolder.nameOf(it) }, repo.photoFolder(), container.vehicleCount())
            }
            folderName = read.first
            photoFolderUri = read.second
            vehicles = read.third
            lastSaved = container.lastBackupAt()
            lastFailed = container.lastBackupFailed()
        }
    }

    private fun keep(context: android.content.Context, persist: Boolean): (Uri) -> Unit = {
        if (persist) {
            context.contentResolver.takePersistableUriPermission(
                it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    /** A picked folder that already holds a backup: the screen asks whether to restore it or replace it. [cars] is null when it can't be read. */
    data class Existing(val uri: Uri, val persist: Boolean, val cars: Int?)

    var existing by mutableStateOf<Existing?>(null)
        private set

    /**
     * The owner picked [uri] (or the photo folder) for the backup: turn it on there and save the first copy. A folder that already holds
     * a backup is not taken over: [existing] is set and the screen asks first. [replace] is the owner's answer "Replace it".
     */
    fun turnOn(context: android.content.Context, uri: Uri?, persist: Boolean = true, replace: Boolean = false) {
        if (uri == null) return
        task {
            when (val result = io { container.turnBackupOn(uri, keep(context.applicationContext, persist), replace) }) {
                is Ok -> error = null
                is Refused -> if (result.code == RepoCodes.BACKUP_EXISTS) {
                    error = null
                    existing = Existing(uri, persist, result.detail.toIntOrNull())
                } else {
                    error = Messages.forCode(result.code, result.detail)
                }
            }
        }
    }

    /** The owner answered the "already has a backup" question: restore it ([restoreIt] true), replace it (false), or leave it (null). */
    fun answerExisting(context: android.content.Context, restoreIt: Boolean?) {
        val asked = existing ?: return
        existing = null
        when (restoreIt) {
            true -> restore(context, asked.uri, asked.persist)
            false -> turnOn(context, asked.uri, asked.persist, replace = true)
            null -> Unit
        }
    }

    fun turnOff() = task {
        when (val result = io { container.turnBackupOff() }) {
            is Ok -> error = null
            is Refused -> error = Messages.forCode(result.code, result.detail)
        }
    }

    fun backUpNow() = task {
        error = if (io { container.backupNow() }) null else Messages.BACKUP_WRITE
    }

    /** The owner picked the folder their backup is in: replace the app's records with it. */
    fun restore(context: android.content.Context, uri: Uri?, persist: Boolean = true) {
        if (uri == null) return
        task {
            when (val result = io { container.restoreFrom(uri, keep(context.applicationContext, persist)) }) {
                is Ok -> {
                    error = null
                    val photosReady = io { container.repository().photoFolder() == null || container.photoFolder.isReady() }
                    restored = restoredText(result.value, photosReady)
                }
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }

    private fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                busy = false
                load()
            }
        }
    }

    companion object {
        fun restoredText(cars: Int, photosReady: Boolean): String {
            val first = if (cars == 1) "Restored 1 car from the backup." else "Restored $cars cars from the backup."
            return if (photosReady) first else "$first Pick your photo folder again (Settings, Photos) so your photos show."
        }

        private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")

        fun savedText(at: Long): String = "Last copy saved " + WHEN.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
    }
}

/**
 * Route `backup`: whether the backup copy is on and where, "Use the photo folder" / "Pick folder" to turn it on, "Back up now",
 * "Change folder" and "Turn off"; then "Restore from backup", which asks first when the app already has cars.
 */
@Composable
fun BackupScreen(container: AppContainer) {
    val vm: BackupViewModel = viewModel { BackupViewModel(container) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.load() }
    val onPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { vm.turnOn(context, it) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { vm.restore(context, it) }
    val start = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Documents")
    // The debug hook stands in for the system folder picker (the tests do not drive it); the test provider needs no kept access.
    val pickOn = {
        val hook = container.folderPickOverride
        if (hook != null) vm.turnOn(context, hook(), persist = false) else onPicker.launch(start)
    }
    val pickRestore = {
        val hook = container.folderPickOverride
        if (hook != null) vm.restore(context, hook(), persist = false) else restorePicker.launch(start)
    }
    var confirmRestore by androidx.compose.runtime.remember { mutableStateOf(false) }
    ScreenFrame(title = "Backup", modifier = Modifier.testTag("backup")) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("backup-scroll"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Keep a copy of your records (cars, inspections, findings, the phone book, lists and settings) in a folder on your phone. " +
                    "The copy is updated a few seconds after every change and stays if the app is uninstalled. Photos are already kept in the photo folder.",
                modifier = Modifier.padding(vertical = 8.dp),
            )
            val folder = vm.folderName
            if (folder == null) {
                Text("Backup is off.", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("backup-state"))
                vm.photoFolderUri?.let { photo ->
                    Button(onClick = { vm.turnOn(context, Uri.parse(photo), persist = false) }, enabled = !vm.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("backup-use-photo-folder")) {
                        Text("Use the photo folder (${SafPhotoFolder.nameOf(photo)})")
                    }
                }
                Button(onClick = pickOn, enabled = !vm.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("backup-pick")) { Text("Pick folder") }
            } else {
                Text("Backup is on, in $folder", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("backup-state"))
                vm.lastSaved?.let { Text(BackupViewModel.savedText(it), modifier = Modifier.testTag("backup-last")) }
                if (vm.lastFailed) {
                    Text(
                        "The last copy could not be saved. Check the folder is still there, or pick it again.",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("backup-failed"),
                    )
                }
                Button(onClick = vm::backUpNow, enabled = !vm.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("backup-now")) { Text("Back up now") }
                TextButton(onClick = pickOn, enabled = !vm.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("backup-change")) { Text("Change folder") }
                TextButton(onClick = vm::turnOff, enabled = !vm.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("backup-off")) { Text("Turn off") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Restore", style = MaterialTheme.typography.titleMedium)
            Text("After reinstalling the app, pick the folder your backup is in to bring your records back. This replaces everything in the app.")
            Button(
                onClick = { if (vm.vehicles > 0) confirmRestore = true else pickRestore() },
                enabled = !vm.busy,
                modifier = Modifier.heightIn(min = 48.dp).testTag("backup-restore"),
            ) { Text("Restore from backup") }
            vm.restored?.let { Text(it, modifier = Modifier.testTag("backup-restored")) }
            ErrorText(vm.error)
        }
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Replace all records?") },
            text = { Text("Everything in the app now (${vm.vehicles} ${if (vm.vehicles == 1) "car" else "cars"} and all their records) is replaced by the backup copy. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmRestore = false; pickRestore() }, modifier = Modifier.testTag("backup-restore-confirm")) { Text("Replace") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestore = false }, modifier = Modifier.testTag("backup-restore-cancel")) { Text("Cancel") }
            },
            modifier = Modifier.testTag("backup-restore-dialog"),
        )
    }
    vm.existing?.let { asked ->
        val cars = asked.cars
        val now = "${vm.vehicles} ${if (vm.vehicles == 1) "car" else "cars"}"
        AlertDialog(
            onDismissRequest = { vm.answerExisting(context, null) },
            title = { Text("This folder already has a backup") },
            text = {
                Text(
                    if (cars != null) {
                        "The backup in this folder holds $cars ${if (cars == 1) "car" else "cars"}. Restore it to bring those records back into " +
                            "the app (this replaces what's in the app now, $now). Or replace the backup with what's in the app now, which deletes " +
                            "the backup in the folder."
                    } else {
                        "There is a Coordinator backup in this folder, but this version of the app can't read it. Replacing it deletes it " +
                            "and saves what's in the app now ($now)."
                    },
                    modifier = Modifier.testTag("backup-exists-text"),
                )
            },
            confirmButton = {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                    if (cars != null) {
                        TextButton(onClick = { vm.answerExisting(context, true) }, modifier = Modifier.testTag("backup-exists-restore")) { Text("Restore it") }
                    }
                    TextButton(onClick = { vm.answerExisting(context, false) }, modifier = Modifier.testTag("backup-exists-replace")) { Text("Replace it") }
                    TextButton(onClick = { vm.answerExisting(context, null) }, modifier = Modifier.testTag("backup-exists-cancel")) { Text("Cancel") }
                }
            },
            modifier = Modifier.testTag("backup-exists-dialog"),
        )
    }
}

/**
 * The offer on the home menu after a fresh install (no cars, backup off, not yet answered): restore from a backup, or "No thanks".
 * [onRestore] goes to the backup screen, where the owner picks the folder.
 */
@Composable
fun RestoreOffer(onRestore: () -> Unit, onNoThanks: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp).testTag("restore-offer"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Used the app before?", style = MaterialTheme.typography.titleMedium)
            Text("If you kept a backup, you can bring your records back from it.")
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRestore, modifier = Modifier.heightIn(min = 48.dp).testTag("restore-offer-yes")) { Text("Restore from backup") }
                TextButton(onClick = onNoThanks, modifier = Modifier.heightIn(min = 48.dp).testTag("restore-offer-no")) { Text("No thanks") }
            }
        }
    }
}
