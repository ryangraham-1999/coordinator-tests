@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.streamlinemyjob.inspect.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Text as CoreText
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.core.ThemeSettings.Accent
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.ui.theme.AdjustedNotes
import com.streamlinemyjob.inspect.ui.theme.ColourDot
import com.streamlinemyjob.inspect.ui.theme.ColourPickerPanel
import com.streamlinemyjob.inspect.ui.theme.LogoView
import com.streamlinemyjob.inspect.ui.theme.appColours
import kotlinx.coroutines.launch

/** The Theme screen's state and actions (designs/stage-4-home-and-theme.md 4.9 "The Theme screen"): every write goes through the Repository, which updates `ThemeState`. */
class ThemeViewModel(private val container: AppContainer) : ViewModel() {
    var logoError by mutableStateOf<String?>(null)
        private set
    var companyText by mutableStateOf(container.themeState.settings.company.orEmpty())
        private set
    var companyError by mutableStateOf<String?>(null)
        private set
    var primaryHex by mutableStateOf("")
        private set
    var secondaryHex by mutableStateOf("")
        private set
    var primaryError by mutableStateOf<String?>(null)
        private set
    var secondaryError by mutableStateOf<String?>(null)
        private set

    fun typeCompany(text: String) {
        companyText = text
        companyError = null
    }

    fun typeHex(which: Accent, text: String) {
        if (which == Accent.PRIMARY) { primaryHex = text; primaryError = null } else { secondaryHex = text; secondaryError = null }
    }

    fun setMode(mode: ThemeMode) {
        viewModelScope.launch { io { container.repository().setThemeMode(mode) } }
    }

    /** [text] is a swatch's hex, a "Your colours" hex, the picker's hex, or what the owner typed. */
    fun setAccent(which: Accent, text: String, typed: Boolean = false) {
        viewModelScope.launch {
            when (val r = io { container.repository().setAccent(which, text) }) {
                is Ok -> if (which == Accent.PRIMARY) { primaryError = null; if (typed) primaryHex = "" } else { secondaryError = null; if (typed) secondaryHex = "" }
                is Refused -> {
                    val m = Messages.forCode(r.code, r.detail)
                    if (which == Accent.PRIMARY) primaryError = m else secondaryError = m
                }
            }
        }
    }

    fun saveCompany() {
        val typed = companyText
        viewModelScope.launch {
            when (val r = io { container.repository().setCompany(typed) }) {
                is Ok -> { companyText = r.value.orEmpty(); companyError = null }
                is Refused -> companyError = Messages.forCode(r.code, r.detail)
            }
        }
    }

    fun pickLogo(uri: android.net.Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            when (val r = io { container.logoStore.save(uri) }) {
                is Ok -> logoError = null
                is Refused -> logoError = Messages.forCode(r.code, r.detail)
            }
        }
    }

    fun useDefaultLogo() {
        viewModelScope.launch {
            io { container.logoStore.clear() }
            logoError = null
        }
    }

    fun reset() {
        viewModelScope.launch {
            io { container.repository().resetTheme() }
            companyText = ""
            companyError = null
            logoError = null
            primaryHex = ""; secondaryHex = ""; primaryError = null; secondaryError = null
        }
    }
}

/** The Theme screen (route `theme`): preview, logo, company name, light or dark, the two colours, and reset. */
@Composable
fun ThemeScreen(container: AppContainer) {
    val vm: ThemeViewModel = viewModel { ThemeViewModel(container) }
    val settings = container.themeState.settings
    var pickerFor by remember { mutableStateOf<Accent?>(null) }
    Box(Modifier.fillMaxSize()) {
    ScreenFrame(title = "Theme") {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).testTag("theme-scroll"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Preview()
            LogoSection(container, vm, settings)
            HorizontalDivider()
            CompanySection(vm, settings)
            HorizontalDivider()
            ModeSection(vm, settings)
            HorizontalDivider()
            AccentSection(vm, settings, Accent.PRIMARY, "Primary colour", "theme-primary") { pickerFor = Accent.PRIMARY }
            HorizontalDivider()
            AccentSection(vm, settings, Accent.SECONDARY, "Secondary colour", "theme-secondary") { pickerFor = Accent.SECONDARY }
            HorizontalDivider()
            ResetSection(vm)
        }
    }
    pickerFor?.let { which ->
        ColourPickerPanel(
            initial = settings.accent(which),
            onUse = { picked -> pickerFor = null; vm.setAccent(which, ThemeColours.formatHex(picked)) },
            onCancel = { pickerFor = null },
        )
    }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))

/** A small copy of the app as the current scheme draws it: the top bar, a home button, a filled button and a selected chip. */
@Composable
private fun Preview() {
    val bar = MaterialTheme.appColours
    Column(Modifier.fillMaxWidth().testTag("theme-preview"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(bar.topBar).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
            Text("Coordinator", color = bar.onTopBar, style = MaterialTheme.typography.titleLarge)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 96.dp, height = 56.dp).background(bar.tile, MaterialTheme.shapes.medium).testTag("theme-preview-tile"), contentAlignment = Alignment.Center) {
                Text("Cars", color = bar.onTile, style = MaterialTheme.typography.titleMedium)
            }
            Button(onClick = {}, modifier = Modifier.heightIn(min = 48.dp).testTag("theme-preview-button")) { Text("Button") }
            FilterChip(selected = true, onClick = {}, label = { Text("Chip") }, modifier = Modifier.heightIn(min = 48.dp).testTag("theme-preview-chip"))
        }
    }
}

@Composable
private fun LogoSection(container: AppContainer, vm: ThemeViewModel, settings: ThemeSettings) {
    val bitmap by produceState<ImageBitmap?>(null, settings.logo) { value = io { container.logoStore.load(settings.logo)?.asImageBitmap() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { vm.pickLogo(it) }
    SectionTitle("Logo")
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LogoView(bitmap, container.drawing, "theme-logo-preview", Modifier.size(96.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val hook = container.logoPickOverride
                    if (hook != null) vm.pickLogo(hook()) else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("theme-logo-pick"),
            ) { Text("Pick logo") }
            if (settings.logo != null) {
                TextButton(onClick = vm::useDefaultLogo, modifier = Modifier.heightIn(min = 48.dp).testTag("theme-logo-default")) { Text("Use default") }
            }
        }
    }
    vm.logoError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("theme-logo-error")) }
}

@Composable
private fun CompanySection(vm: ThemeViewModel, settings: ThemeSettings) {
    SectionTitle("Company name")
    OutlinedTextField(
        value = vm.companyText,
        onValueChange = vm::typeCompany,
        label = { Text("Company name") },
        singleLine = true,
        supportingText = { Text("${CoreText.codePoints(vm.companyText)}/${ThemeSettings.COMPANY_MAX}", modifier = Modifier.testTag("theme-company-counter")) },
        modifier = Modifier.fillMaxWidth().testTag("theme-company"),
    )
    vm.companyError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("theme-company-error")) }
    Button(
        onClick = vm::saveCompany,
        enabled = vm.companyText != settings.company.orEmpty(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("theme-company-save"),
    ) { Text("Save") }
}

@Composable
private fun ModeSection(vm: ThemeViewModel, settings: ThemeSettings) {
    SectionTitle("Light or dark")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((mode, label) in listOf(ThemeMode.SYSTEM to "Follow phone", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")) {
            FilterChip(
                selected = settings.mode == mode,
                onClick = { vm.setMode(mode) },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("theme-mode-${mode.stored}"),
            )
        }
    }
}

@Composable
private fun AccentSection(vm: ThemeViewModel, settings: ThemeSettings, which: Accent, title: String, prefix: String, openPicker: () -> Unit) {
    val current = settings.accent(which)
    val hexText = if (which == Accent.PRIMARY) vm.primaryHex else vm.secondaryHex
    val error = if (which == Accent.PRIMARY) vm.primaryError else vm.secondaryError
    SectionTitle(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((name, colour) in ThemeColours.Swatches) {
            ColourDot(colour, colour == current, name, "$prefix-swatch:${ThemeColours.formatHex(colour)}") { vm.setAccent(which, ThemeColours.formatHex(colour)) }
        }
    }
    if (settings.custom.isNotEmpty()) {
        Text("Your colours", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (colour in settings.custom) {
                ColourDot(colour, colour == current, ThemeColours.formatHex(colour), "$prefix-custom:${ThemeColours.formatHex(colour)}") { vm.setAccent(which, ThemeColours.formatHex(colour)) }
            }
        }
    }
    Text("${ThemeColours.formatHex(current)} · RGB ${ThemeColours.formatRgb(current)}", modifier = Modifier.testTag("$prefix-codes"))
    OutlinedButton(onClick = openPicker, modifier = Modifier.heightIn(min = 48.dp).testTag("$prefix-picker")) { Text("Pick a colour") }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = hexText,
            onValueChange = { vm.typeHex(which, it) },
            label = { Text("Hex or RGB code") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("$prefix-hex"),
        )
        Button(onClick = { vm.setAccent(which, hexText, typed = true) }, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp).testTag("$prefix-hex-use")) { Text("Use") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$prefix-hex-error")) }
    AdjustedNotes(current, prefix)
}

@Composable
private fun ResetSection(vm: ThemeViewModel) {
    var asking by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { asking = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("theme-reset")) { Text("Reset theme") }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            text = { Text("Reset the theme to the app's own colours, logo and name?") },
            confirmButton = { TextButton(onClick = { asking = false; vm.reset() }, modifier = Modifier.heightIn(min = 48.dp).testTag("confirm")) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { asking = false }, modifier = Modifier.heightIn(min = 48.dp).testTag("cancel")) { Text("Cancel") } },
            modifier = Modifier.testTag("theme-reset-dialog"),
        )
    }
}
