package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.PersonFields
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import kotlinx.coroutines.launch

/** One active action on the form: [defaultPersonId] and [defaultName] are the action's default now, if it has anyone. */
data class ActionChoice(val id: String, val name: String, val defaultPersonId: String?, val defaultName: String?)

/** The form's fields that can show a problem under them (4.9). */
enum class PersonField { NAME, TITLE, DOES, PHONE, EMAIL, KIND }

/** The person form (4.9): add, or edit [personId]; [prefillName] and [prefillPhone] are only for a new person (the contact pick, S3.7). */
class PersonFormViewModel(
    private val container: AppContainer,
    private val personId: String?,
    prefillName: String?,
    prefillPhone: String?,
) : ViewModel() {
    var name by mutableStateOf(if (personId == null) prefillName.orEmpty() else "")
    var title by mutableStateOf("")
    /** "Who answers": the names of the people who answer a shared company line (External only; stored in the old `does` column). */
    var does by mutableStateOf("")
    var phone by mutableStateOf(if (personId == null) prefillPhone.orEmpty() else "")
    var email by mutableStateOf("")

    /** Null until Internal or External is picked; stays null for a new person (choice 2). */
    var internal by mutableStateOf<Boolean?>(null)
    var whatsapp by mutableStateOf(false)
    var ticked by mutableStateOf<Set<String>>(emptySet())
    var choices by mutableStateOf<List<ActionChoice>>(emptyList())
        private set
    var problems by mutableStateOf<Map<PersonField, String>>(emptyMap())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Set on `SAME_NAME_UNCONFIRMED`: the dialog's text (4.5). */
    var sameNameText by mutableStateOf<String?>(null)
        private set

    private var loaded = false

    /** What the form opened with (4.8): a new person's contact prefill counts as opened with; an edit's own details. */
    private val tracker = ChangeTracker { listOf(name, title, does, phone, email, internal, whatsapp, ticked) }
    val guard = DiscardGuard { tracker.changed }

    // A new person opens at once, with the contact prefill (see the vehicle form).
    init {
        if (personId == null) tracker.markOpened()
    }

    fun load() {
        if (loaded) return
        loaded = true
        viewModelScope.launch {
            val data = io {
                val repository = container.repository()
                val active = repository.whoDoesWhat().filter { !it.removed }.map { a ->
                    val default = a.contractors.firstOrNull { it.isDefault }
                    ActionChoice(a.actionId, a.name, default?.person?.id, default?.person?.name)
                }
                val person = personId?.let { repository.person(it) }
                val mine = personId?.let { id -> repository.actionsFor(id).filter { !it.removed }.map { it.actionId }.toSet() }.orEmpty()
                Triple(active, person, mine)
            }
            choices = data.first
            data.second?.let { p ->
                name = if (!p.internal && p.jobTitle != null && com.streamlinemyjob.inspect.core.Text.key(p.name) == com.streamlinemyjob.inspect.core.Text.key(p.jobTitle)) "" else p.name // a company-only entry shows no name
                title = p.jobTitle.orEmpty(); does = p.does.orEmpty(); phone = p.phone.orEmpty(); email = p.email.orEmpty()
                internal = p.internal
                whatsapp = p.whatsapp
            }
            ticked = data.third
            if (personId != null) tracker.markOpened()
        }
    }

    fun toggle(actionId: String, on: Boolean) {
        ticked = if (on) ticked + actionId else ticked - actionId
    }

    /** A field's error goes as soon as the field is edited, so "Type a name." does not stay under a name that has been typed. */
    fun clearProblem(field: PersonField) {
        if (field in problems) problems = problems - field
    }

    fun dismissSameName() {
        sameNameText = null
    }

    /** Saves; [saved] gets the person's id, choice 13's lines for the person screen, and whether the person is new. */
    fun save(confirmedSameName: Boolean, saved: (String, List<String>, Boolean) -> Unit) {
        val fields = PersonFields(name, title, does, phone, email, internal, whatsapp)
        val wanted = ticked
        sameNameText = null
        viewModelScope.launch {
            val result = io {
                val repository = container.repository()
                if (personId == null) {
                    repository.addPerson(fields, wanted, confirmedSameName)
                } else {
                    when (val r = repository.editPerson(personId, fields, wanted, confirmedSameName)) {
                        is Ok -> Ok(PeopleText.promotionLines(container, r.value))
                        is Refused -> r
                    }
                }
            }
            when (result) {
                is Ok -> {
                    problems = emptyMap(); error = null
                    @Suppress("UNCHECKED_CAST")
                    if (personId == null) saved(result.value as String, emptyList(), true) else saved(personId, result.value as List<String>, false)
                }
                is Refused -> show(result)
            }
        }
    }

    private fun show(r: Refused) {
        val code = r.code
        val field = when {
            code.startsWith("PERSON_NAME_") -> PersonField.NAME
            code.startsWith("PERSON_TITLE_") -> PersonField.TITLE
            code.startsWith("PERSON_DOES_") -> PersonField.DOES
            code.startsWith("PHONE_") -> PersonField.PHONE
            code == Codes.EMAIL_BAD -> PersonField.EMAIL
            code == RepoCodes.PERSON_KIND_NOT_PICKED -> PersonField.KIND
            else -> null
        }
        problems = emptyMap(); error = null
        when {
            code == RepoCodes.SAME_NAME_UNCONFIRMED -> sameNameText = Messages.sameName(r.detail)
            field != null -> problems = mapOf(field to Messages.forCode(code, r.detail))
            else -> error = Messages.forCode(code, r.detail)
        }
    }
}

@Composable
fun PersonFormScreen(
    container: AppContainer,
    personId: String?,
    prefillName: String?,
    prefillPhone: String?,
    saved: (String, List<String>, Boolean) -> Unit,
) {
    val vm: PersonFormViewModel = viewModel { PersonFormViewModel(container, personId, prefillName, prefillPhone) }
    LaunchedEffect(Unit) { vm.load() }
    val formScroll = rememberScrollState()
    ScreenFrame(title = if (personId == null) "Add person" else "Edit person", guard = vm.guard, scroll = formScroll, bottomAction = BottomAction("person-save", "Save") { vm.save(false, saved) }) {
        Column(Modifier.verticalScroll(formScroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ErrorText(vm.error)
            Field("person-name", if (vm.internal == false) "Name (empty if it is a company line)" else "Name", vm.name, { vm.name = it; vm.clearProblem(PersonField.NAME) }, vm.problems[PersonField.NAME], KeyboardType.Text, KeyboardCapitalization.Words)
            Field("person-title", PeopleText.titleLabel(vm.internal), vm.title, { vm.title = it; vm.clearProblem(PersonField.TITLE) }, vm.problems[PersonField.TITLE], KeyboardType.Text, KeyboardCapitalization.Sentences)
            if (vm.internal == false) {
                Field("person-does", "Who answers (names)", vm.does, { vm.does = it; vm.clearProblem(PersonField.DOES) }, vm.problems[PersonField.DOES], KeyboardType.Text, KeyboardCapitalization.Words)
            }
            Field("person-phone", "Phone", vm.phone, { vm.phone = it; vm.clearProblem(PersonField.PHONE) }, vm.problems[PersonField.PHONE], KeyboardType.Phone, KeyboardCapitalization.None)
            Field("person-email", "Email", vm.email, { vm.email = it; vm.clearProblem(PersonField.EMAIL) }, vm.problems[PersonField.EMAIL], KeyboardType.Email, KeyboardCapitalization.None)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text("Text via WhatsApp", modifier = Modifier.weight(1f))
                Switch(checked = vm.whatsapp, onCheckedChange = { vm.whatsapp = it }, modifier = Modifier.testTag("person-whatsapp"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                FilterChip(selected = vm.internal == true, onClick = { vm.internal = true; vm.clearProblem(PersonField.KIND) }, label = { Text("Internal") }, modifier = Modifier.testTag("person-internal"))
                FilterChip(selected = vm.internal == false, onClick = { vm.internal = false; vm.clearProblem(PersonField.KIND) }, label = { Text("External") }, modifier = Modifier.testTag("person-external"))
            }
            vm.problems[PersonField.KIND]?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("person-kind-error"))
            }
            Text("Jobs they do", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            vm.choices.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = a.id in vm.ticked, onCheckedChange = { vm.toggle(a.id, it) }, modifier = Modifier.testTag("person-action:${a.id}"))
                    Column {
                        Text(a.name)
                        // Under a ticked action that has a different default (4.9).
                        if (a.id in vm.ticked && a.defaultName != null && a.defaultPersonId != personId) {
                            Text("Default is ${a.defaultName}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("person-action-default:${a.id}"))
                        }
                    }
                }
            }
        }
    }
    vm.sameNameText?.let { text ->
        AlertDialog(
            onDismissRequest = vm::dismissSameName,
            text = { Text(text, modifier = Modifier.testTag("same-name-text")) },
            confirmButton = { TextButton(onClick = { vm.save(true, saved) }, modifier = Modifier.testTag("confirm")) { Text("Save anyway") } },
            dismissButton = { TextButton(onClick = vm::dismissSameName, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Field(
    tag: String,
    label: String,
    value: String,
    onChange: (String) -> Unit,
    problem: String?,
    type: KeyboardType,
    caps: KeyboardCapitalization,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = problem != null,
        keyboardOptions = KeyboardOptions(keyboardType = type, capitalization = caps),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
    if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error"))
}
