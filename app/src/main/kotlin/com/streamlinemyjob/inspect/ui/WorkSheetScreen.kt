package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Dates
import com.streamlinemyjob.inspect.core.WorkSheetText
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.SheetEntry
import com.streamlinemyjob.inspect.export.FileSharer
import com.streamlinemyjob.inspect.export.WorkSheetFile
import kotlinx.coroutines.launch

/**
 * The Work sheet screen (stage 7 design 4.6, route `work-sheet`): the cars that have an inspection, a tick box each, "Tick changed since last export",
 * "Clear ticks" and "Make file (n cars)". A car counts as exported only when an app is picked in the share sheet.
 */
class WorkSheetViewModel(private val container: AppContainer) : ViewModel() {
    var entries by mutableStateOf<List<SheetEntry>?>(null)
        private set
    var ticked by mutableStateOf<Set<String>>(emptySet())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun load() {
        viewModelScope.launch {
            io { WorkSheetFile.cleanOld(container.exportDir, System.currentTimeMillis()) }
            entries = io { container.repository().workSheetEntries() }
            // keep only ticks of cars still listed
            ticked = ticked.intersect(entries.orEmpty().map { it.vehicleId }.toSet())
        }
    }

    fun toggle(id: String) {
        ticked = if (id in ticked) ticked - id else ticked + id
    }

    fun tickChanged() {
        ticked = entries.orEmpty().filter { it.state.needsExport }.map { it.vehicleId }.toSet()
    }

    fun clear() {
        ticked = emptySet()
    }

    /**
     * Builds the rows as they are now, writes the file and hands it to [sharer]. Through the share menu ([toExcel] false) the marks are written
     * when an app is picked; "Open in Excel" ([toExcel] true) writes them as soon as Excel (or another spreadsheet app) has been opened.
     */
    fun makeFile(sharer: FileSharer, toExcel: Boolean = false) {
        val ids = ticked
        if (ids.isEmpty()) return
        viewModelScope.launch {
            message = null
            val (file, rows) = io {
                val rows = container.repository().workSheetRowsFor(ids)
                WorkSheetFile.write(container.exportDir, rows.map { it.second }, container.now()) to rows
            }
            val mark: () -> Unit = {
                viewModelScope.launch {
                    val hashes = rows.associate { it.first to it.second.hash }
                    val n = (io { container.repository().markExported(hashes) } as? Ok)?.value ?: 0
                    message = (if (toExcel) "Opened " else "Shared ") + "$n " + if (n == 1) "car" else "cars"
                    ticked = emptySet()
                    entries = io { container.repository().workSheetEntries() }
                }
            }
            if (toExcel) {
                if (sharer.openIn(com.streamlinemyjob.inspect.export.AndroidFileSharer.EXCEL, file, WorkSheetFile.MIME)) mark()
                else message = "No app on the phone can open the file. Install Excel from the Play Store."
            } else {
                val opened = sharer.share(file, WorkSheetFile.MIME, mark)
                if (!opened) message = "No app could take the file."
            }
        }
    }
}

@Composable
fun WorkSheetScreen(container: AppContainer) {
    val vm: WorkSheetViewModel = viewModel { WorkSheetViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    val context = LocalContext.current
    val sharer = remember(context) { container.sharer(context) }
    DisposableEffect(sharer) { onDispose { sharer.close() } }
    val entries = vm.entries
    val n = vm.ticked.size
    ScreenFrame(
        title = "Work sheet",
        bottomAction = BottomAction("sheet-make", "Make file ($n ${if (n == 1) "car" else "cars"})", enabled = n > 0) { vm.makeFile(sharer) },
    ) {
        if (entries == null) return@ScreenFrame
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = vm::tickChanged, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sheet-tick-changed")) { Text("Tick changed since last export") }
            OutlinedButton(onClick = vm::clear, modifier = Modifier.heightIn(min = 48.dp).testTag("sheet-clear")) { Text("Clear ticks") }
        }
        // Open in Excel (17 Dec): Excel takes a file through "open", not through the share menu.
        Button(
            onClick = { vm.makeFile(sharer, toExcel = true) },
            enabled = n > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sheet-excel"),
        ) { Text("Open in Excel ($n ${if (n == 1) "car" else "cars"})") }
        vm.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp).testTag("sheet-message")) }
        if (entries.isEmpty()) {
            Text("No cars with an inspection yet.", modifier = Modifier.testTag("sheet-empty"))
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("sheet-scroll")) {
            items(entries, key = { it.vehicleId }) { e ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { vm.toggle(e.vehicleId) }.testTag("sheet-row:${e.vehicleId}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = e.vehicleId in vm.ticked, onCheckedChange = { vm.toggle(e.vehicleId) }, modifier = Modifier.testTag("sheet-tick:${e.vehicleId}"))
                    Column(Modifier.weight(1f)) {
                        Text(e.regDisplay, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Inspected " + Dates.format(Dates.fromStored(e.newestDate)) + " · " + WorkSheetText.state(e.state),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("sheet-state:${e.vehicleId}"),
                        )
                        if (e.row.alloyFinishMissing) {
                            Text("Alloy finish not set", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                HorizontalDivider()
            }
            item(key = "paste-help") {
                Text(WorkSheetText.PASTE_HELP, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp).testTag("sheet-paste-help"))
            }
        }
    }
}
