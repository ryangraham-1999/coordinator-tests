package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.ui.theme.Plate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Dates
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import com.streamlinemyjob.inspect.ui.theme.LogoView
import com.streamlinemyjob.inspect.ui.theme.appColours
import com.streamlinemyjob.inspect.ui.theme.rememberLogo

/** One big button of the home menu (designs/stage-4-home-and-theme.md 4.6): its tag is `home-tile:<id>`. */
class HomeItem(val id: String, val label: String, val icon: ImageVector, val route: String)

/**
 * The home menu's buttons, in order (4.6). Stages 5 and 7 add items before `settings`. The walk and the tests read this list, so a new item
 * without a working route fails them.
 */
val HomeItems: List<HomeItem> by lazy {
    listOf(
        HomeItem("cars", "Cars", AppIcons.Car, Routes.VEHICLES),
        HomeItem("people", "Phone book", AppIcons.People, Routes.PEOPLE),
        HomeItem("work-sheet", "Work sheet", AppIcons.Export, Routes.WORK_SHEET),
        HomeItem("settings", "Settings", AppIcons.Settings, Routes.SETTINGS),
    )
}

/**
 * The home menu (route `home`, 4.6): the banner with the logo and the company name, the reg search, and the big buttons. A search replaces the
 * buttons with its results. The search is the car list's own ([VehiclesViewModel], which uses `Repository.searchVehicles` unchanged).
 */
@Composable
fun HomeScreen(container: AppContainer, openVehicle: (String) -> Unit, openRoute: (String) -> Unit) {
    val vm: VehiclesViewModel = androidx.lifecycle.viewmodel.compose.viewModel { VehiclesViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    val settings = container.themeState.settings
    val bar = MaterialTheme.appColours
    val logo = rememberLogo(container, settings.logo)
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.fillMaxWidth().background(bar.topBar).testTag("home-banner")) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 88.dp).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (logo.loaded) {
                        LogoView(logo.bitmap, container.drawing, if (logo.bitmap == null) "home-logo-default" else "home-logo", Modifier.size(56.dp))
                    } else {
                        Box(Modifier.size(56.dp))
                    }
                    Text(
                        settings.company ?: "Coordinator",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = bar.onTopBar,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).testTag("home-company"),
                    )
                }
            }
            OutlinedTextField(
                value = vm.query,
                onValueChange = vm::search,
                label = { Text("Search regs") },
                singleLine = true,
                keyboardOptions = RegKeyboard,
                leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                trailingIcon = if (vm.query.isEmpty()) null else {
                    { IconAction(AppIcons.Clear, "Clear search", { vm.search("") }, Modifier.testTag("home-search-clear")) }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("home-search"),
            )
            if (vm.query.isEmpty()) {
                // After a fresh install (no cars, backup off), offer to bring the records back from a backup until the owner answers.
                var offer by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    offer = io { container.restoreOfferWanted() && container.backupUri == null && container.vehicleCount() == 0 }
                }
                if (offer) {
                    RestoreOffer(
                        onRestore = { openRoute(Routes.BACKUP) },
                        onNoThanks = {
                            offer = false
                            container.restoreOfferDone()
                        },
                    )
                }
                Tiles(openRoute)
            } else {
                Results(vm, openVehicle)
            }
        }
    }
}

@Composable
private fun Tiles(openRoute: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("home-tiles"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (row in HomeItems.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (item in row) {
                    Tile(item, { openRoute(item.route) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Tile(item: HomeItem, onClick: () -> Unit, modifier: Modifier) {
    val colours = MaterialTheme.appColours
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = colours.tile,
        contentColor = colours.onTile,
        modifier = modifier.heightIn(min = 112.dp).testTag("home-tile:${item.id}"),
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(item.icon, contentDescription = null, modifier = Modifier.size(40.dp))
            Text(item.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Results(vm: VehiclesViewModel, openVehicle: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("home-results")) {
        vm.addFromSearch?.let { reg ->
            item(key = "add-from-search") {
                Text(
                    "Add $reg",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().clickable { vm.addFromSearch(openVehicle) }.padding(vertical = 12.dp).testTag("home-add-from-search"),
                )
            }
        }
        if (vm.settledQuery == vm.query && vm.rows.isEmpty() && vm.addFromSearch == null && vm.query.isNotBlank()) {
            item(key = "no-match") {
                Text("No car matches.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp).testTag("home-no-match"))
            }
        }
        items(vm.rows, key = { it.id }) { row ->
            TapRow(onClick = { openVehicle(row.id) }, modifier = Modifier.testTag("home-result:${row.id}")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Plate(row.regDisplay)
                    Text(row.latest?.let { Dates.format(it) } ?: "No inspections", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
                }
            }
            HorizontalDivider()
        }
    }
}
