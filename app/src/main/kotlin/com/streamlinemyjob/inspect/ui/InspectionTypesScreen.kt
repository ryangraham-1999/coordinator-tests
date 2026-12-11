package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.InspectionType
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import kotlinx.coroutines.launch

/** Inspection types (stage 5): the list of types, a box to add one, and Hide / Show on each. Types are never renamed or deleted. */
class InspectionTypesViewModel(private val container: AppContainer) : ViewModel() {
    var types by mutableStateOf<List<InspectionType>>(emptyList())
        private set
    var newName by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun load() {
        viewModelScope.launch { types = io { container.repository().inspectionTypes() } }
    }

    fun typeName(text: String) { newName = text }

    fun add() {
        val typed = newName
        viewModelScope.launch {
            when (val result = io { container.repository().addInspectionType(typed) }) {
                is Ok -> { newName = ""; error = null; load() }
                is Refused -> error = Messages.forCode(result.code, result.detail, typed.trim())
            }
        }
    }

    fun setHidden(id: String, hidden: Boolean) {
        viewModelScope.launch {
            io { container.repository().setInspectionTypeHidden(id, hidden) }
            load()
        }
    }
}

@Composable
fun InspectionTypesScreen(container: AppContainer) {
    val vm: InspectionTypesViewModel = viewModel { InspectionTypesViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    ScreenFrame(title = "Inspection types") {
        Text(
            "Hidden types are not offered for new inspections. Inspections that already use one keep it.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().testTag("inspection-types-list")) {
            items(vm.types, key = { it.id }) { type ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("type-row:${type.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(type.name, style = MaterialTheme.typography.titleMedium)
                        if (type.hidden) Text("Hidden", style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = { vm.setHidden(type.id, !type.hidden) }, modifier = Modifier.heightIn(min = 48.dp).testTag("type-toggle:${type.id}")) {
                        Text(if (type.hidden) "Show" else "Hide")
                    }
                }
                HorizontalDivider()
            }
            item(key = "add") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    OutlinedTextField(
                        value = vm.newName,
                        onValueChange = vm::typeName,
                        label = { Text("New inspection type") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("type-add-input"),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        Button(onClick = vm::add, modifier = Modifier.heightIn(min = 48.dp).testTag("type-add")) { Text("Add") }
                    }
                    ErrorText(vm.error)
                }
            }
        }
    }
}
