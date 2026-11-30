package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.data.PersonWithActions
import kotlinx.coroutines.launch

/** What one row of the phone book shows (4.9). */
data class PersonRowItem(val id: String, val name: String, val sub: String?, val kind: String, val jobs: String?)

/**
 * The phone book (4.9): every person is read once when the screen opens and after each change; search and the filters run in
 * memory (4.3), never as a database query.
 */
class PeopleViewModel(private val container: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf(People.Filter.ALL)
        private set

    /** False until the first read has finished, so "No one in the phone book yet." does not flash while loading. */
    var loaded by mutableStateOf(false)
        private set

    /** Whether the phone book itself is empty (not just the search). */
    var empty by mutableStateOf(false)
        private set
    var shown by mutableStateOf<List<PersonRowItem>>(emptyList())
        private set

    private var all: List<PersonWithActions> = emptyList()
    private var entries: List<People.Entry> = emptyList()
    private var byId: Map<String, PersonWithActions> = emptyMap()

    fun load() {
        viewModelScope.launch {
            val people = io { container.repository().people() }
            all = people
            entries = people.map { it.entry() }
            byId = people.associateBy { it.person.id }
            empty = people.isEmpty()
            loaded = true
            refresh()
        }
    }

    fun search(text: String) {
        query = text
        refresh()
    }

    fun pick(f: People.Filter) {
        filter = f
        refresh()
    }

    private fun refresh() {
        shown = People.search(entries, query, filter).map { e ->
            val p = byId.getValue(e.id)
            PersonRowItem(
                p.person.id,
                p.person.name,
                PeopleText.sub(p.person.jobTitle, p.person.does),
                PeopleText.kind(p.person.internal),
                PeopleText.jobsLine(p.actions.map { it.name to it.isDefault }),
            )
        }
    }
}

@Composable
fun PeopleScreen(container: AppContainer, notes: List<String>, openPerson: (String) -> Unit, newPerson: () -> Unit, notesShown: () -> Unit) {
    val vm: PeopleViewModel = viewModel { PeopleViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(notes) { if (notes.isNotEmpty()) notesShown() }
    var kept by remember { mutableStateOf(emptyList<String>()) }
    if (notes.isNotEmpty()) kept = notes
    ScreenFrame(title = "Phone book") {
        OutlinedTextField(
            value = vm.query,
            onValueChange = vm::search,
            label = { Text("Search people") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("people-search"),
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterTab("people-filter-all", "All", vm.filter == People.Filter.ALL) { vm.pick(People.Filter.ALL) }
            FilterTab("people-filter-internal", "Internal", vm.filter == People.Filter.INTERNAL) { vm.pick(People.Filter.INTERNAL) }
            FilterTab("people-filter-external", "External", vm.filter == People.Filter.EXTERNAL) { vm.pick(People.Filter.EXTERNAL) }
            FilterTab("people-filter-contractors", "Contractors", vm.filter == People.Filter.CONTRACTORS) { vm.pick(People.Filter.CONTRACTORS) }
        }
        Button(onClick = newPerson, modifier = Modifier.padding(vertical = 4.dp).testTag("person-new")) { Text("Add person") }
        kept.forEachIndexed { i, line -> Text(line, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 2.dp).testTag("note:$i")) }
        if (vm.loaded) {
            when {
                vm.empty -> Text("No one in the phone book yet.", modifier = Modifier.padding(vertical = 8.dp).testTag("people-empty"))
                vm.shown.isEmpty() -> Text("No one matches.", modifier = Modifier.padding(vertical = 8.dp).testTag("people-nomatch-broken"))
                else -> Text(PeopleText.count(vm.shown.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("people-count"))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag("people-list")) {
            items(vm.shown, key = { it.id }) { row ->
                Column(Modifier.fillMaxWidth().clickable { openPerson(row.id) }.padding(vertical = 10.dp).testTag("person-row:${row.id}")) {
                    Text(row.name, style = MaterialTheme.typography.titleMedium)
                    row.sub?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text(row.kind, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("person-kind:${row.id}"))
                    row.jobs?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("person-jobs:${row.id}")) }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun FilterTab(tag: String, label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) }, modifier = Modifier.testTag(tag))
}
