package com.streamlinemyjob.inspect.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.core.PeopleCsv
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.PersonFields
import com.streamlinemyjob.inspect.data.Refused
import kotlinx.coroutines.launch

/**
 * The CSV import preview (designs/stage-3-phone-book.md 4.6, 4.9). The picked file's bytes are read once and held here; the preview
 * is worked out from them and the phone book as it is when the screen opens, and writes nothing. Nothing is imported until Import.
 */
class ImportPreviewViewModel(private val container: AppContainer, private val uri: Uri) : ViewModel() {
    /** What the screen shows: null until the file has been read. */
    var preview by mutableStateOf<PeopleCsv.Preview?>(null)
        private set

    /** The text of a refusal or a read failure, shown in `error`. */
    var error by mutableStateOf<String?>(null)
        private set

    /** The answer to "Mark these <k> people as:"; null until a chip is picked (choice 2). */
    var kind by mutableStateOf<Boolean?>(null)
    var importing by mutableStateOf(false)
        private set

    private var started = false

    fun load(resolver: ContentResolver) {
        if (started) return
        started = true
        viewModelScope.launch {
            val result = io {
                val bytes = try {
                    readAtMost(resolver, uri)
                } catch (e: Exception) {
                    return@io null
                }
                val existing = container.repository().people().map { PeopleCsv.PersonKey(it.person.name, it.person.phone, it.person.email) }
                PeopleCsv.preview(bytes, existing)
            }
            when (result) {
                null -> error = Messages.CSV_UNREADABLE
                is PeopleCsv.Preview.Refused -> error = when (result.problem.code) {
                    Codes.CSV_TOO_BIG -> Messages.CSV_TOO_BIG
                    Codes.CSV_NO_NAME_COLUMN -> Messages.CSV_NO_NAME_COLUMN
                    Codes.CSV_BAD_QUOTES -> Messages.csvBadQuotes(result.problem.detail)
                    else -> result.problem.toString()
                }
                is PeopleCsv.Preview.Ready -> preview = result
            }
        }
    }

    /** Whether Import may be pressed: something to add, and an answer given when some rows have none (choice 2). */
    fun canImport(): Boolean {
        val p = preview as? PeopleCsv.Preview.Ready ?: return false
        return !importing && p.toAdd.isNotEmpty() && (p.notGivenCount == 0 || kind != null)
    }

    /** Calls `importPeople` once with the previewed rows; [done] gets the number added. Rows not given take the answer in [kind]. */
    fun import(done: (Int) -> Unit) {
        val p = preview as? PeopleCsv.Preview.Ready ?: return
        if (!canImport()) return
        importing = true
        val answer = kind
        val rows = p.toAdd.map { PersonFields(it.name, it.jobTitle, it.does, it.phone, it.email, it.internal ?: answer) }
        viewModelScope.launch {
            val result = io { container.repository().importPeople(rows) }
            importing = false
            when (result) {
                is Ok -> done(result.value.added)
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }

    private fun readAtMost(resolver: ContentResolver, uri: Uri): ByteArray {
        val limit = PeopleCsv.MAX_BYTES + 1
        val input = resolver.openInputStream(uri) ?: throw java.io.IOException("no stream")
        input.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() < limit) {
                val n = s.read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }
    }
}

@Composable
fun ImportPreviewScreen(container: AppContainer, uri: Uri, imported: (Int) -> Unit, cancel: () -> Unit) {
    val vm: ImportPreviewViewModel = viewModel(key = uri.toString()) { ImportPreviewViewModel(container, uri) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.load(context.contentResolver) }
    ScreenFrame(title = "Import people") {
        ErrorText(vm.error)
        val p = vm.preview as? PeopleCsv.Preview.Ready
        if (p != null) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("import-list")) {
                item { Text(ImportText.toAdd(p.toAdd.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("import-add")) }
                if (p.alreadyCount > 0) item { Text(ImportText.already(p.alreadyCount), modifier = Modifier.testTag("import-already")) }
                if (p.repeatedCount > 0) item { Text(ImportText.repeated(p.repeatedCount), modifier = Modifier.testTag("import-repeated")) }
                if (p.skipped.isNotEmpty()) {
                    item { Text(ImportText.skipped(p.skipped.size), modifier = Modifier.testTag("import-skipped")) }
                    items(p.skipped, key = { "skip:${it.line}" }) { s ->
                        Text(ImportText.skipRow(s.line, s.problem), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("import-skip-row:${s.line}"))
                    }
                }
                if (p.unusedHeadings.isNotEmpty()) item { Text(ImportText.unused(p.unusedHeadings), modifier = Modifier.testTag("import-unused")) }
                item { Text(ImportText.encoding(p.encoding == PeopleCsv.Encoding.WINDOWS_1252), modifier = Modifier.testTag("import-encoding")) }
                if (p.notGivenCount > 0) {
                    item {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text(ImportText.markAs(p.notGivenCount), modifier = Modifier.testTag("import-kind"))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = vm.kind == true, onClick = { vm.kind = true }, label = { Text("Internal") }, modifier = Modifier.testTag("import-kind-internal"))
                                FilterChip(selected = vm.kind == false, onClick = { vm.kind = false }, label = { Text("External") }, modifier = Modifier.testTag("import-kind-external"))
                            }
                        }
                    }
                }
                items(p.toAdd, key = { "add:${it.line}" }) { r ->
                    Text(r.name, modifier = Modifier.padding(vertical = 2.dp).testTag("import-person:${r.line}"))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            Button(onClick = { vm.import(imported) }, enabled = vm.canImport(), modifier = Modifier.testTag("import-confirm")) {
                Text(ImportText.confirm(p?.toAdd?.size ?: 0))
            }
            OutlinedButton(onClick = cancel, modifier = Modifier.testTag("import-cancel")) { Text("Cancel") }
        }
    }
}
