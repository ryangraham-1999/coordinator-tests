package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.FastConfig
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.Role
import kotlinx.coroutines.launch

/**
 * Settings > Fast mode (stage 6 design 4.7). Three sections: area lists (a step picker and an on/off switch each),
 * damage types and fixes (a tick box per step each). Every change is kept at once. Removed lists and values are not shown.
 */
class FastModeSettingsViewModel(private val container: AppContainer) : ViewModel() {
    var config by mutableStateOf<FastConfig?>(null)
        private set

    fun load() {
        viewModelScope.launch { config = io { container.repository().fastConfig() } }
    }

    fun pickStep(listId: String, step: FastStep?) = change { setFastListStep(listId, step?.code) }

    fun setOn(listId: String, on: Boolean) = change { setFastListOn(listId, on) }

    fun setFit(valueId: String, step: FastStep, fits: Boolean) = change { setFastValueFit(valueId, step.code, fits) }

    private fun change(write: com.streamlinemyjob.inspect.data.Repository.() -> Unit) {
        viewModelScope.launch {
            io { container.repository().write() }
            config = io { container.repository().fastConfig() }
        }
    }
}

/** The values (not removed) of every list (not removed) with [role], in list order then value order. */
private fun liveValuesOf(role: Role, config: FastConfig) =
    config.lists.filter { it.role == role && !it.removed }.sortedBy { it.position }
        .flatMap { l -> config.values.filter { it.listId == l.id && !it.removed }.sortedBy { it.position } }

@Composable
private fun Heading(id: String, text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).testTag("fast-settings-section:$id"),
    )
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun FastModeSettingsScreen(container: AppContainer) {
    val vm: FastModeSettingsViewModel = viewModel { FastModeSettingsViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    val config = vm.config
    ScreenFrame(title = "Fast mode") {
        if (config == null) return@ScreenFrame
        val areaLists = config.lists.filter { it.role == Role.AREA && !it.removed }
        val damage = liveValuesOf(Role.DAMAGE, config)
        val fixes = liveValuesOf(Role.ACTION, config)
        LazyColumn(Modifier.fillMaxWidth().testTag("fast-settings-scroll")) {
            item(key = "h-areas") { Heading("areas", "Area lists") }
            items(areaLists, key = { "area:${it.id}" }) { list ->
                val row = config.listSteps.firstOrNull { it.listId == list.id }
                val step = row?.step
                val on = row?.on ?: true
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("fast-area-row:${list.id}")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(list.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Switch(checked = on, onCheckedChange = { vm.setOn(list.id, it) }, modifier = Modifier.testTag("fast-list-on:${list.id}"))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in FastStep.entries) {
                            FilterChip(
                                selected = step == s,
                                onClick = { vm.pickStep(list.id, s) },
                                label = { Text(s.label) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("fast-list-step:${list.id}:${s.code}"),
                            )
                        }
                        FilterChip(
                            selected = step == null,
                            onClick = { vm.pickStep(list.id, null) },
                            label = { Text("None") },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("fast-list-step:${list.id}:NONE"),
                        )
                    }
                }
                HorizontalDivider()
            }
            item(key = "h-damage") { Heading("damage", "Damage types") }
            items(damage, key = { "damage:${it.id}" }) { v -> FitRow(v.id, v.name, config, vm) }
            item(key = "h-fixes") { Heading("fixes", "Fixes") }
            items(fixes, key = { "fix:${it.id}" }) { v -> FitRow(v.id, v.name, config, vm) }
        }
    }
}

@Composable
private fun FitRow(valueId: String, name: String, config: FastConfig, vm: FastModeSettingsViewModel) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("fast-fit-row:$valueId"), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        for (s in FastStep.entries) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.label.take(1), style = MaterialTheme.typography.labelSmall)
                Checkbox(
                    checked = FastMode.fits(valueId, s, config),
                    onCheckedChange = { vm.setFit(valueId, s, it) },
                    modifier = Modifier.testTag("fast-fit:$valueId:${s.code}"),
                )
            }
        }
    }
    HorizontalDivider()
}
