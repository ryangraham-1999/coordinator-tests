package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.ui.theme.AppIcons
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.streamlinemyjob.inspect.data.Person
import com.streamlinemyjob.inspect.data.PersonAction
import com.streamlinemyjob.inspect.data.Refused
import kotlinx.coroutines.launch

/** What the delete dialog says (4.9, choice 10), worked out before it opens. */
data class DeleteLines(val title: String, val jobs: String?, val promotions: List<String>)

/** The person screen (4.9). */
class PersonViewModel(private val container: AppContainer, private val personId: String) : ViewModel() {
    var person by mutableStateOf<Person?>(null)
        private set
    var actions by mutableStateOf<List<PersonAction>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
    var deleteLines by mutableStateOf<DeleteLines?>(null)
        private set

    fun load() {
        viewModelScope.launch {
            val loaded = io {
                val repository = container.repository()
                repository.person(personId) to repository.actionsFor(personId)
            }
            person = loaded.first
            actions = loaded.second
        }
    }

    fun askDelete() {
        val p = person ?: return
        viewModelScope.launch {
            deleteLines = io {
                val repository = container.repository()
                val counts = repository.countsForPerson(personId)
                val actionNames = repository.whoDoesWhat().associate { it.actionId to it.name }
                DeleteLines(
                    PeopleText.deleteTitle(p.name),
                    counts.actions.takeIf { it.isNotEmpty() }?.let { PeopleText.deleteJobs(it.map { a -> a.name }) },
                    counts.promotions.mapNotNull { pr ->
                        val other = repository.person(pr.newDefaultPersonId) ?: return@mapNotNull null
                        PeopleText.deletePromotion(other.name, actionNames[pr.actionId] ?: return@mapNotNull null)
                    },
                )
            }
        }
    }

    fun cancelDelete() {
        deleteLines = null
    }

    /** Deletes the person; [deleted] gets choice 13's lines for the phone book to show. */
    fun delete(deleted: (List<String>) -> Unit) {
        viewModelScope.launch {
            val result = io {
                val repository = container.repository()
                val r = repository.deletePerson(personId)
                if (r is Ok) Ok(PeopleText.promotionLines(container, r.value)) else r
            }
            deleteLines = null
            when (result) {
                is Ok -> @Suppress("UNCHECKED_CAST") deleted(result.value as List<String>)
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }
}

@Composable
fun PersonScreen(
    container: AppContainer,
    personId: String,
    notes: List<String>,
    edit: () -> Unit,
    deleted: (List<String>) -> Unit,
    notesShown: () -> Unit,
) {
    val vm: PersonViewModel = viewModel { PersonViewModel(container, personId) }
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(notes) { if (notes.isNotEmpty()) notesShown() }
    var kept by remember { mutableStateOf(emptyList<String>()) }
    if (notes.isNotEmpty()) kept = notes
    val context = LocalContext.current
    val outside = remember(context) { container.outside(context) }
    val person = vm.person
    ScreenFrame(
        title = person?.name ?: "Person",
        actions = { IconAction(AppIcons.Edit, "Edit", edit, Modifier.testTag("person-edit")) },
        menu = listOf(MenuItem("person-delete", "Delete", destructive = true, onClick = vm::askDelete)),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ErrorText(vm.error)
            kept.forEachIndexed { i, line -> Text(line, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 2.dp).testTag("note:$i")) }
            if (person != null) {
                Text(person.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("person-view-name"))
                person.jobTitle?.takeIf { PeopleText.sub(it, person.name) != null }?.let { Text(it, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("person-view-title")) }
                if (!person.internal) person.does?.let { Text("Who answers: $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("person-view-does")) }
                Text(PeopleText.kind(person.internal), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("person-view-kind"))
                person.phone?.let { phone ->
                    Text(phone, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp).testTag("person-view-phone"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (!outside.dial(phone)) vm.error = Messages.NO_APP }, modifier = Modifier.testTag("person-call")) { Text("Call") }
                        OutlinedButton(
                            onClick = {
                                if (person.whatsapp) { if (!outside.whatsapp(phone)) vm.error = Messages.NO_WHATSAPP }
                                else if (!outside.text(phone)) vm.error = Messages.NO_APP
                            },
                            modifier = Modifier.testTag("person-text"),
                        ) { Text(if (person.whatsapp) "Text (WhatsApp)" else "Text") }
                    }
                }
                person.email?.let { email ->
                    Text(email, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp).testTag("person-view-email"))
                    Button(onClick = { if (!outside.email(email)) vm.error = Messages.NO_APP }, modifier = Modifier.testTag("person-email")) { Text("Email") }
                }
                Text("Jobs they do", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
                Column(Modifier.testTag("person-jobs")) {
                    if (vm.actions.isEmpty()) Text("None yet", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("person-jobs-none"))
                    vm.actions.forEach { a ->
                        val label = buildString {
                            append(a.name)
                            if (a.isDefault) append(" - Default")
                            if (a.removed) append(" (removed)")
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (a.removed) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag("person-job:${a.actionId}"),
                        )
                    }
                }
            }
        }
    }
    vm.deleteLines?.let { lines ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(lines.title, modifier = Modifier.testTag("delete-title")) },
            text = {
                Column(Modifier.testTag("delete-text")) {
                    lines.jobs?.let { Text(it, modifier = Modifier.testTag("delete-jobs")) }
                    lines.promotions.forEachIndexed { i, l -> Text(l, modifier = Modifier.testTag("delete-promotion:$i")) }
                    Text(PeopleText.DELETE_WARNING)
                }
            },
            confirmButton = { TextButton(onClick = { vm.delete(deleted) }, modifier = Modifier.testTag("confirm")) { Text("Delete") } },
            dismissButton = { TextButton(onClick = vm::cancelDelete, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}
