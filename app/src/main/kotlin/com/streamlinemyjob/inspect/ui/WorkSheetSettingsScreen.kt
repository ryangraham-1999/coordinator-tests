package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.streamlinemyjob.inspect.core.AreaRole
import com.streamlinemyjob.inspect.core.DamageGroup
import com.streamlinemyjob.inspect.core.FastConfig
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.WorkSheet
import kotlinx.coroutines.launch

/** What Settings > Work sheet export shows: the lists and values (as fast mode reads them) with the saved groups and roles. */
data class WorkSheetSettings(val config: FastConfig, val rules: WorkSheet.Rules)

/**
 * Settings > Work sheet export (stage 7 design choice 5, 4.3). Damage types go to Powerpolish, Touch In or none (body work); area lists are
 * Alloys, Not on the sheet, or By damage. Every change is kept at once. Removed lists and values are not shown.
 */
class WorkSheetSettingsViewModel(private val container: AppContainer) : ViewModel() {
    var settings by mutableStateOf<WorkSheetSettings?>(null)
        private set

    fun load() {
        viewModelScope.launch { settings = io { read() } }
    }

    private fun read(): WorkSheetSettings {
        val repo = container.repository()
        return WorkSheetSettings(repo.fastConfig(), repo.workSheetRules())
    }

    fun pickGroup(valueId: String, group: DamageGroup?) = change { setExportDamageGroup(valueId, group?.name) }

    fun pickRole(listId: String, role: AreaRole?) = change { setExportAreaRole(listId, role?.name) }

    private fun change(write: com.streamlinemyjob.inspect.data.Repository.() -> Unit) {
        viewModelScope.launch {
            io { container.repository().write() }
            settings = io { read() }
        }
    }
}

@Composable
private fun Heading(id: String, text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).testTag("sheet-settings-section:$id"),
    )
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WorkSheetSettingsScreen(container: AppContainer) {
    val vm: WorkSheetSettingsViewModel = viewModel { WorkSheetSettingsViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    val settings = vm.settings
    ScreenFrame(title = "Work sheet export") {
        if (settings == null) return@ScreenFrame
        val config = settings.config
        val areaLists = config.lists.filter { it.role == Role.AREA && !it.removed }.sortedBy { it.position }
        val damage = config.lists.filter { it.role == Role.DAMAGE && !it.removed }.sortedBy { it.position }
            .flatMap { l -> config.values.filter { it.listId == l.id && !it.removed }.sortedBy { it.position } }
        LazyColumn(Modifier.fillMaxWidth().testTag("sheet-settings-scroll")) {
            item(key = "h-damage") { Heading("damage", "Damage types: which column") }
            item(key = "damage-help") {
                Text("Anything left on None goes under Body work.", style = MaterialTheme.typography.bodyMedium)
            }
            items(damage, key = { "damage:${it.id}" }) { v ->
                val group = settings.rules.damageGroups[v.id]
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("sheet-damage-row:${v.id}")) {
                    Text(v.name, style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Powerpolish", group == DamageGroup.POWERPOLISH, "sheet-damage:${v.id}:POWERPOLISH") { vm.pickGroup(v.id, DamageGroup.POWERPOLISH) }
                        Chip("Touch In", group == DamageGroup.TOUCH_IN, "sheet-damage:${v.id}:TOUCH_IN") { vm.pickGroup(v.id, DamageGroup.TOUCH_IN) }
                        Chip("None", group == null, "sheet-damage:${v.id}:NONE") { vm.pickGroup(v.id, null) }
                    }
                }
                HorizontalDivider()
            }
            item(key = "h-areas") { Heading("areas", "Area lists") }
            items(areaLists, key = { "area:${it.id}" }) { list ->
                val role = settings.rules.areaRoles[list.id]
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("sheet-area-row:${list.id}")) {
                    Text(list.name, style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Alloys", role == AreaRole.ALLOYS, "sheet-area:${list.id}:ALLOYS") { vm.pickRole(list.id, AreaRole.ALLOYS) }
                        Chip("Not on the sheet", role == AreaRole.OFF, "sheet-area:${list.id}:OFF") { vm.pickRole(list.id, AreaRole.OFF) }
                        Chip("By damage", role == null, "sheet-area:${list.id}:NONE") { vm.pickRole(list.id, null) }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Chip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp).testTag(tag))
}
