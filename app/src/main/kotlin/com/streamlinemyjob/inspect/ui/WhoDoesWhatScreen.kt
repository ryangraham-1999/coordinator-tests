package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.data.ActionContractors
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.PersonWithActions
import com.streamlinemyjob.inspect.data.Refused
import kotlinx.coroutines.launch

/** One person the add dialog offers (4.9): not yet linked to the action being added to. */
data class PickerPerson(val id: String, val name: String, val sub: String?)

/**
 * The Who does what screen (designs/stage-3-phone-book.md 4.9, choices 12 to 17). Every change goes through the Repository
 * (one transaction each), then the screen is read again from the database, so what it shows is always what is stored.
 */
class WhoDoesWhatViewModel(private val container: AppContainer) : ViewModel() {
    var actions by mutableStateOf<List<ActionContractors>>(emptyList())
        private set

    /** How many active actions have no one (choice 16). */
    var noOne by mutableStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set

    /** Choice 13's lines for the changes made on this screen, shown until the next change. */
    var notes by mutableStateOf<List<String>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The action the add dialog is open for, or null. */
    var pickerAction by mutableStateOf<String?>(null)
        private set
    var pickerQuery by mutableStateOf("")
        private set
    var pickerPeople by mutableStateOf<List<PickerPerson>>(emptyList())
        private set

    private var book: List<PersonWithActions> = emptyList()

    fun load() {
        viewModelScope.launch { reload() }
    }

    private suspend fun reload() {
        val data = io {
            val repository = container.repository()
            Triple(repository.whoDoesWhat(), repository.actionsWithNoContractor().size, repository.people())
        }
        actions = data.first
        noOne = maxOf(0, data.second - 1)
        book = data.third
        loaded = true
        refreshPicker()
    }

    fun openPicker(actionId: String) {
        pickerAction = actionId
        pickerQuery = ""
        refreshPicker()
    }

    fun closePicker() {
        pickerAction = null
    }

    fun searchPicker(text: String) {
        pickerQuery = text
        refreshPicker()
    }

    /** The people not yet linked to the action, matched with 4.3's search (in memory), in the phone book's order. */
    private fun refreshPicker() {
        val id = pickerAction ?: return
        val linked = actions.firstOrNull { it.actionId == id }?.contractors?.map { it.person.id }?.toSet().orEmpty()
        val byId = book.associateBy { it.person.id }
        val candidates = book.filter { it.person.id !in linked }.map { it.entry() }
        pickerPeople = People.search(candidates, pickerQuery, People.Filter.ALL).map { e ->
            val p = byId.getValue(e.id).person
            PickerPerson(p.id, p.name, PeopleText.sub(p.jobTitle, p.does))
        }
    }

    fun add(actionId: String, personId: String) {
        viewModelScope.launch {
            when (val result = io { container.repository().linkContractor(actionId, personId) }) {
                is Ok -> { error = null; notes = emptyList(); pickerAction = null }
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
            reload()
        }
    }

    fun remove(actionId: String, personId: String) {
        viewModelScope.launch {
            val (done, lines) = io {
                val done = container.repository().unlinkContractor(actionId, personId)
                // Choice 13's line comes from the promotion the removal returned.
                done to ((done as? Ok)?.value?.let { PeopleText.promotionLines(container, listOf(it)) } ?: emptyList())
            }
            when (done) {
                is Ok -> { error = null; notes = emptyList() }
                is Refused -> error = Messages.forCode(done.code, done.detail)
            }
            reload()
        }
    }

    fun makeDefault(actionId: String, personId: String) {
        viewModelScope.launch {
            when (val result = io { container.repository().setDefaultContractor(actionId, personId) }) {
                is Ok -> { error = null; notes = emptyList() }
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
            reload()
        }
    }
}

@Composable
fun WhoDoesWhatScreen(container: AppContainer) {
    val vm: WhoDoesWhatViewModel = viewModel { WhoDoesWhatViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    val active = vm.actions.filter { !it.removed }
    val removed = vm.actions.filter { it.removed }
    ScreenFrame(title = "Who does what") {
        if (vm.noOne > 0) {
            Text(
                if (vm.noOne == 1) "1 action has no one yet" else "${vm.noOne} actions have no one yet",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(vertical = 8.dp).testTag("no-contractor-count"),
            )
        }
        vm.notes.forEachIndexed { i, line -> Text(line, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 2.dp).testTag("note:$i")) }
        ErrorText(vm.error)
        LazyColumn(Modifier.fillMaxWidth().testTag("who-does-what-list")) {
            items(active, key = { "a:" + it.actionId }) { action -> ActionCard(vm, action, canAdd = true) }
            if (removed.isNotEmpty()) {
                item(key = "removed-heading") {
                    Text(
                        "Removed actions",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).testTag("removed-actions"),
                    )
                }
                items(removed, key = { "r:" + it.actionId }) { action -> ActionCard(vm, action, canAdd = false) }
            }
        }
    }
    vm.pickerAction?.let { actionId ->
        val name = vm.actions.firstOrNull { it.actionId == actionId }?.name.orEmpty()
        AlertDialog(
            onDismissRequest = vm::closePicker,
            title = { Text("Add person to $name") },
            text = {
                Column(Modifier.testTag("contractor-picker")) {
                    OutlinedTextField(
                        value = vm.pickerQuery,
                        onValueChange = vm::searchPicker,
                        label = { Text("Search people") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("contractor-picker-search"),
                    )
                    if (vm.pickerPeople.isEmpty()) {
                        Text("No one else in the phone book", modifier = Modifier.padding(vertical = 8.dp).testTag("contractor-picker-empty"))
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("contractor-picker-list")) {
                            items(vm.pickerPeople, key = { it.id }) { p ->
                                Column(Modifier.fillMaxWidth().clickable { vm.add(actionId, p.id) }.padding(vertical = 8.dp).testTag("contractor-pick:${p.id}")) {
                                    Text(p.name, style = MaterialTheme.typography.titleSmall)
                                    p.sub?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::closePicker, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActionCard(vm: WhoDoesWhatViewModel, action: ActionContractors, canAdd: Boolean) {
    val grey = if (action.removed) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("action-card:${action.actionId}")) {
        Text(action.name, style = MaterialTheme.typography.titleMedium, color = grey)
        if (action.contractors.isEmpty()) {
            Text("No one yet", style = MaterialTheme.typography.bodyMedium, color = grey, modifier = Modifier.testTag("action-none-yet:${action.actionId}"))
        }
        for (c in action.contractors) {
            Row(Modifier.fillMaxWidth().testTag("contractor:${action.actionId}:${c.person.id}")) {
                RadioButton(
                    selected = false,
                    onClick = { vm.makeDefault(action.actionId, c.person.id) },
                    modifier = Modifier.testTag("contractor-default:${action.actionId}:${c.person.id}"),
                )
                Column(Modifier.weight(1f).padding(top = 12.dp)) {
                    Text(c.person.name, color = grey, modifier = Modifier.testTag("contractor-name:${action.actionId}:${c.person.id}"))
                }
                TextButton(onClick = { vm.remove(action.actionId, c.person.id) }, modifier = Modifier.testTag("contractor-remove:${action.actionId}:${c.person.id}")) { Text("Remove") }
            }
        }
        if (canAdd) {
            TextButton(onClick = { vm.openPicker(action.actionId) }, modifier = Modifier.testTag("contractor-add:${action.actionId}")) { Text("Add person") }
        }
        HorizontalDivider()
    }
}
