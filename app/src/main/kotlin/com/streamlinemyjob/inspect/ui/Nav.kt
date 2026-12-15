package com.streamlinemyjob.inspect.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Dot

/** Routes of the screens in designs/stage-1-foundation.md 4.16 built so far, and the launch screen and home menu (stage 4 design 4.4, 4.6). */
object Routes {
    const val LAUNCH = "launch"
    const val HOME = "home"
    const val VEHICLES = "vehicles"
    const val VEHICLE_FORM = "vehicle-form?vehicleId={vehicleId}"
    const val VEHICLE = "vehicle/{vehicleId}"
    const val INSPECTION_FORM = "inspection-form/{vehicleId}?inspectionId={inspectionId}"
    const val INSPECTION = "inspection/{inspectionId}"
    const val FINDING = "finding/{inspectionId}?findingId={findingId}&dotX={dotX}&dotY={dotY}&gallery={gallery}"
    const val SETTINGS = "settings"
    const val LIST_EDITOR = "list/{listId}"
    const val REGION_LINKS = "region-links"
    const val THEME = "theme"
    const val BACKUP = "backup"
    const val INSPECTION_TYPES = "inspection-types"
    const val FAST_MODE_SETTINGS = "settings/fast-mode"
    const val WORK_SHEET_SETTINGS = "settings/work-sheet"
    const val WORK_SHEET = "work-sheet"
    const val PHOTO_FOLDER = "photo-folder?changing={changing}&then={then}&gallery={gallery}"
    const val CAMERA = "camera/{findingId}"
    const val FAST = "fast/{inspectionId}?tab={tab}"
    const val FAST_FINDING = "fast-finding/{inspectionId}/{step}?area={area}"
    const val PHOTO = "photo/{photoId}"
    const val PEOPLE = "people"
    const val WHO_DOES_WHAT = "who-does-what"
    const val IMPORT_PREVIEW = "import-preview?uri={uri}"
    const val PERSON = "person/{personId}"
    const val PERSON_FORM = "person-form?personId={personId}&name={name}&phone={phone}"

    fun importPreview(uri: android.net.Uri) = "import-preview?uri=${android.net.Uri.encode(uri.toString())}"

    fun person(personId: String) = "person/$personId"

    /** [personId] edits that person; [name] and [phone] are only used by a new person (the contact pick, stage 3 design 4.9). */
    fun personForm(personId: String? = null, name: String? = null, phone: String? = null): String {
        val args = listOfNotNull(
            personId?.let { "personId=$it" },
            name?.let { "name=${android.net.Uri.encode(it)}" },
            phone?.let { "phone=${android.net.Uri.encode(it)}" },
        )
        return if (args.isEmpty()) "person-form" else "person-form?" + args.joinToString("&")
    }

    fun camera(findingId: String) = "camera/$findingId"
    /** Fast mode on [tab] (a [com.streamlinemyjob.inspect.core.FastTab] name); with none it opens on Interior. */
    fun fast(inspectionId: String, tab: com.streamlinemyjob.inspect.core.FastTab? = null) =
        if (tab == null) "fast/$inspectionId" else "fast/$inspectionId?tab=${tab.name}"
    /** [area] is a part already chosen (a tap on the inspection screen's car): the finding skips Which part?. */
    fun fastFinding(inspectionId: String, step: String, area: String? = null) =
        if (area == null) "fast-finding/$inspectionId/$step" else "fast-finding/$inspectionId/$step?area=$area"
    fun photo(photoId: String) = "photo/$photoId"

    /** [thenCamera] is the finding whose camera opens once a folder is picked (4.12); [changing] is the Settings case. */
    fun photoFolder(changing: Boolean = false, thenCamera: String? = null, thenGallery: Boolean = false, thenFast: String? = null): String = when {
        thenFast != null -> "photo-folder?then=fast:$thenFast"  // "<inspection>:<step>" or "<inspection>:<step>:<area>"
        thenCamera != null -> "photo-folder?then=$thenCamera"
        thenGallery -> "photo-folder?gallery=true"
        changing -> "photo-folder?changing=true"
        else -> "photo-folder"
    }
    fun vehicleForm(vehicleId: String? = null) = if (vehicleId == null) "vehicle-form" else "vehicle-form?vehicleId=$vehicleId"
    fun vehicle(vehicleId: String) = "vehicle/$vehicleId"
    fun inspectionForm(vehicleId: String, inspectionId: String? = null) =
        if (inspectionId == null) "inspection-form/$vehicleId" else "inspection-form/$vehicleId?inspectionId=$inspectionId"
    fun inspection(inspectionId: String) = "inspection/$inspectionId"
    fun listEditor(listId: String) = "list/$listId"
    fun finding(inspectionId: String, findingId: String? = null, gallery: Boolean = false) =
        if (findingId == null) "finding/$inspectionId" else "finding/$inspectionId?findingId=$findingId" + if (gallery) "&gallery=true" else ""

    /** A new finding that starts with a dot made by a tap on the Inspection screen's drawing (4.28). */
    fun findingAt(inspectionId: String, dot: Dot) = "finding/$inspectionId?dotX=${dot.x}&dotY=${dot.y}"
}

/** Set on the finding editor's back stack entry by the folder screen: open the gallery picker now (4.12, 4.7a). */
private const val OPEN_GALLERY = "openGallery"

@Composable
fun CoordinatorNav(container: AppContainer, nav: NavHostController = rememberNavController(), showLaunch: Boolean = false) {
    androidx.compose.runtime.DisposableEffect(nav) {
        NavHook.set(nav)
        onDispose { NavHook.set(null) }
    }
    val optional = { name: String -> navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null } }
    androidx.compose.runtime.CompositionLocalProvider(LocalNav provides nav) {
    NavHost(navController = nav, startDestination = if (showLaunch) Routes.LAUNCH else Routes.HOME) {
        // selftest anchor: an extra route
        composable(Routes.LAUNCH) {
            LaunchScreen(container) { nav.navigate(Routes.HOME) { popUpTo(Routes.LAUNCH) { inclusive = true } } }
        }
        composable(Routes.HOME) {
            HomeScreen(container, openVehicle = { nav.navigate(Routes.vehicle(it)) }, openRoute = { nav.navigate(it) })
        }
        composable(Routes.VEHICLES) {
            VehiclesScreen(
                container,
                openVehicle = { nav.navigate(Routes.vehicle(it)) },
                newVehicle = { nav.navigate(Routes.vehicleForm()) },
            )
        }
        composable(Routes.PEOPLE) { entry ->
            val notes by entry.savedStateHandle.getStateFlow(NOTES_KEY, emptyList<String>()).collectAsState()
            val imported by entry.savedStateHandle.getStateFlow<String?>(IMPORTED_KEY, null).collectAsState()
            PeopleScreen(
                container,
                notes,
                imported,
                openPerson = { nav.navigate(Routes.person(it)) },
                newPerson = { nav.navigate(Routes.personForm()) },
                importCsv = { nav.navigate(Routes.importPreview(it)) },
                personFromContact = { name, phone -> nav.navigate(Routes.personForm(name = name, phone = phone)) },
                notesShown = { entry.savedStateHandle[NOTES_KEY] = emptyList<String>() },
                importedShown = { entry.savedStateHandle[IMPORTED_KEY] = null },
            )
        }
        composable(Routes.IMPORT_PREVIEW, arguments = listOf(navArgument("uri") { type = NavType.StringType })) { entry ->
            val uri = android.net.Uri.parse(entry.arguments!!.getString("uri")!!)
            ImportPreviewScreen(
                container,
                uri,
                imported = { n ->
                    nav.previousBackStackEntry?.savedStateHandle?.set(IMPORTED_KEY, ImportText.added(n))
                    nav.popBackStack()
                },
                cancel = { nav.popBackStack() },
            )
        }
        composable(Routes.PERSON, arguments = listOf(navArgument("personId") { type = NavType.StringType })) { entry ->
            val personId = entry.arguments!!.getString("personId")!!
            val notes by entry.savedStateHandle.getStateFlow(NOTES_KEY, emptyList<String>()).collectAsState()
            PersonScreen(
                container,
                personId,
                notes,
                edit = { nav.navigate(Routes.personForm(personId)) },
                deleted = { lines ->
                    nav.previousBackStackEntry?.savedStateHandle?.set(NOTES_KEY, ArrayList(lines))
                    nav.popBackStack()
                },
                notesShown = { entry.savedStateHandle[NOTES_KEY] = emptyList<String>() },
            )
        }
        composable(Routes.PERSON_FORM, arguments = listOf(optional("personId"), optional("name"), optional("phone"))) { entry ->
            val editing = entry.arguments?.getString("personId")
            PersonFormScreen(
                container,
                personId = editing,
                prefillName = entry.arguments?.getString("name"),
                prefillPhone = entry.arguments?.getString("phone"),
                saved = { id, lines, wasNew ->
                    if (wasNew) {
                        nav.navigate(Routes.person(id)) { popUpTo(Routes.PERSON_FORM) { inclusive = true } }
                    } else {
                        // Back on the person screen, which shows choice 13's lines for any promotion the unticking made.
                        nav.previousBackStackEntry?.savedStateHandle?.set(NOTES_KEY, ArrayList(lines))
                        nav.popBackStack()
                    }
                },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                container,
                openList = { nav.navigate(Routes.listEditor(it)) },
                openRegionLinks = { nav.navigate(Routes.REGION_LINKS) },
                openPhotoFolder = { nav.navigate(Routes.photoFolder(changing = true)) },
                openWhoDoesWhat = { nav.navigate(Routes.WHO_DOES_WHAT) },
                openTheme = { nav.navigate(Routes.THEME) },
                openBackup = { nav.navigate(Routes.BACKUP) },
                openInspectionTypes = { nav.navigate(Routes.INSPECTION_TYPES) },
                openFastMode = { nav.navigate(Routes.FAST_MODE_SETTINGS) },
                openWorkSheet = { nav.navigate(Routes.WORK_SHEET_SETTINGS) },
            )
        }
        composable(Routes.THEME) { ThemeScreen(container) }
        composable(Routes.BACKUP) { BackupScreen(container) }
        composable(Routes.INSPECTION_TYPES) { InspectionTypesScreen(container) }
        composable(Routes.FAST_MODE_SETTINGS) { FastModeSettingsScreen(container) }
        composable(Routes.WORK_SHEET_SETTINGS) { WorkSheetSettingsScreen(container) }
        composable(Routes.WORK_SHEET) { WorkSheetScreen(container) }
        composable(Routes.WHO_DOES_WHAT) { WhoDoesWhatScreen(container) }
        composable(Routes.PHOTO_FOLDER, arguments = listOf(optional("changing"), optional("then"), optional("gallery"))) { entry ->
            val then = entry.arguments?.getString("then")
            val thenGallery = entry.arguments?.getString("gallery") == "true"
            PhotoFolderScreen(
                container,
                changing = entry.arguments?.getString("changing") == "true",
                // After a pick the owner carries on to the camera they were going to (4.12); from Settings it goes back.
                done = {
                    if (then != null && then.startsWith("fast:")) {
                        // Fast mode's Add finding (4.5): the folder is picked first, then the Photo step opens.
                        val parts = then.removePrefix("fast:").split(":", limit = 3)
                        nav.navigate(Routes.fastFinding(parts[0], parts[1], parts.getOrNull(2)))  { popUpTo(Routes.PHOTO_FOLDER) { inclusive = true } }
                    } else if (then != null) {
                        nav.navigate(Routes.camera(then)) { popUpTo(Routes.PHOTO_FOLDER) { inclusive = true } }
                    } else {
                        // "Add from gallery" sent the owner here: back on the finding, its picker opens by itself, as the camera does.
                        if (thenGallery) nav.previousBackStackEntry?.savedStateHandle?.set(OPEN_GALLERY, true)
                        nav.popBackStack()
                    }
                },
            )
        }
        composable(Routes.CAMERA, arguments = listOf(navArgument("findingId") { type = NavType.StringType })) { entry ->
            CameraScreen(container, entry.arguments!!.getString("findingId")!!, done = { nav.popBackStack() })
        }
        // Stage 6: the finding steps (Photo, Which part?; Damage and Fix follow in the next step).
        composable(Routes.FAST_FINDING, arguments = listOf(navArgument("inspectionId") { type = NavType.StringType }, navArgument("step") { type = NavType.StringType }, optional("area"))) { entry ->
            val step = com.streamlinemyjob.inspect.core.FastStep.fromCode(entry.arguments?.getString("step"))
            if (step != null) FastFindingScreen(container, entry.arguments!!.getString("inspectionId")!!, step, leave = { nav.popBackStack() }, presetArea = entry.arguments?.getString("area"))
        }
        composable(Routes.FAST, arguments = listOf(navArgument("inspectionId") { type = NavType.StringType }, optional("tab"))) { entry ->
            val inspectionId = entry.arguments!!.getString("inspectionId")!!
            val tab = com.streamlinemyjob.inspect.core.FastTab.entries.firstOrNull { it.name == entry.arguments?.getString("tab") }
                ?: com.streamlinemyjob.inspect.core.FastTab.INTERIOR
            FastModeScreen(
                container, inspectionId, tab,
                editMileage = { vehicleId -> nav.navigate(Routes.inspectionForm(vehicleId, inspectionId)) },
                addFinding = { step, folderReady ->
                    nav.navigate(if (folderReady) Routes.fastFinding(inspectionId, step.code) else Routes.photoFolder(thenFast = "$inspectionId:${step.code}"))
                },
                openFinding = { nav.navigate(Routes.finding(inspectionId, it)) },
                leave = { nav.popBackStack() },
            )
        }
        composable(Routes.PHOTO, arguments = listOf(navArgument("photoId") { type = NavType.StringType })) { entry ->
            PhotoViewerScreen(container, entry.arguments!!.getString("photoId")!!, done = { nav.popBackStack() })
        }
        composable(Routes.REGION_LINKS) { RegionLinksScreen(container) }
        composable(Routes.LIST_EDITOR, arguments = listOf(navArgument("listId") { type = NavType.StringType })) { entry ->
            ListEditorScreen(container, entry.arguments!!.getString("listId")!!)
        }
        composable(Routes.VEHICLE_FORM, arguments = listOf(optional("vehicleId"))) { entry ->
            val editing = entry.arguments?.getString("vehicleId")
            VehicleFormScreen(
                container,
                vehicleId = editing,
                saved = { id ->
                    if (editing == null) {
                        nav.navigate(Routes.vehicle(id)) { popUpTo(Routes.VEHICLE_FORM) { inclusive = true } }
                    } else {
                        nav.popBackStack()
                    }
                },
                // Opens that car in place of the form (4.8), so Back goes where the owner came from, not always to the car list.
                openExisting = { id ->
                    nav.navigate(Routes.vehicle(id)) { popUpTo(Routes.VEHICLE_FORM) { inclusive = true } }
                },
            )
        }
        composable(Routes.VEHICLE, arguments = listOf(navArgument("vehicleId") { type = NavType.StringType })) { entry ->
            val vehicleId = entry.arguments!!.getString("vehicleId")!!
            VehicleScreen(
                container,
                vehicleId,
                edit = { nav.navigate(Routes.vehicleForm(vehicleId)) },
                // One step back (choice 21): the car list, or home with its search, wherever the car was opened from.
                deleted = { nav.popBackStack() },
                openInspection = { nav.navigate(Routes.inspection(it)) },
                newInspection = { nav.navigate(Routes.inspectionForm(vehicleId)) },
            )
        }
        composable(
            Routes.INSPECTION_FORM,
            arguments = listOf(navArgument("vehicleId") { type = NavType.StringType }, optional("inspectionId")),
        ) { entry ->
            val vehicleId = entry.arguments!!.getString("vehicleId")!!
            val editing = entry.arguments?.getString("inspectionId")
            InspectionFormScreen(
                container,
                vehicleId = vehicleId,
                inspectionId = editing,
                saved = { id ->
                    if (editing == null) {
                        // 4.8: a new inspection goes on into fast mode, Interior tab; Back from there lands on the inspection screen.
                        nav.navigate(Routes.inspection(id)) { popUpTo(Routes.INSPECTION_FORM) { inclusive = true } }
                        nav.navigate(Routes.fast(id, com.streamlinemyjob.inspect.core.FastTab.INTERIOR))
                    } else {
                        nav.popBackStack()
                    }
                },
            )
        }
        composable(Routes.INSPECTION, arguments = listOf(navArgument("inspectionId") { type = NavType.StringType })) { entry ->
            val inspectionId = entry.arguments!!.getString("inspectionId")!!
            InspectionScreen(
                container,
                inspectionId,
                edit = { vehicleId -> nav.navigate(Routes.inspectionForm(vehicleId, inspectionId)) },
                deleted = { nav.popBackStack() },
                addFinding = { nav.navigate(Routes.finding(inspectionId)) },
                openFinding = { nav.navigate(Routes.finding(inspectionId, it)) },
                addFindingAt = { nav.navigate(Routes.findingAt(inspectionId, it)) },
                openFast = { nav.navigate(Routes.fast(inspectionId, it)) },
                // A tap on a part: fast mode opens on its tab, with a new finding for that part started on top (photo, damage, fix).
                addDamageAt = { tab, step, area, folderReady ->
                    nav.navigate(Routes.fast(inspectionId, tab))
                    nav.navigate(if (folderReady) Routes.fastFinding(inspectionId, step.code, area) else Routes.photoFolder(thenFast = "$inspectionId:${step.code}:$area"))
                },
            )
        }
        composable(
            Routes.FINDING,
            arguments = listOf(navArgument("inspectionId") { type = NavType.StringType }, optional("findingId"), optional("dotX"), optional("dotY"), optional("gallery")),
        ) { entry ->
            val inspectionId = entry.arguments!!.getString("inspectionId")!!
            val x = entry.arguments?.getString("dotX")?.toDoubleOrNull()
            val y = entry.arguments?.getString("dotY")?.toDoubleOrNull()
            val openGalleryAfterFolder by entry.savedStateHandle.getStateFlow(OPEN_GALLERY, false).collectAsState()
            FindingEditorScreen(
                container, inspectionId, entry.arguments?.getString("findingId"), done = { nav.popBackStack() },
                openCamera = { id, wasNew, folderReady ->
                    // A finding saved by "Take photo" turns this screen into that finding's edit screen (C1), so Back from the camera lands on it.
                    if (wasNew) nav.navigate(Routes.finding(inspectionId, id)) { popUpTo(Routes.FINDING) { inclusive = true } }
                    nav.navigate(if (folderReady) Routes.camera(id) else Routes.photoFolder(thenCamera = id))
                },
                openPhoto = { nav.navigate(Routes.photo(it)) },
                // "Add from gallery" (4.7a): a new finding is saved first and this screen becomes its edit screen, which opens the picker
                // (when the folder is ready); with no ready folder the folder screen comes first and Back from it lands on the finding.
                openGallery = { id, wasNew, folderReady ->
                    if (wasNew) nav.navigate(Routes.finding(inspectionId, id, gallery = folderReady)) { popUpTo(Routes.FINDING) { inclusive = true } }
                    if (!folderReady) nav.navigate(Routes.photoFolder(thenGallery = true))
                },
                startGallery = entry.arguments?.getString("gallery") == "true" || openGalleryAfterFolder,
                galleryStarted = { entry.savedStateHandle[OPEN_GALLERY] = false },
                startDot = if (x != null && y != null) Dot(x, y) else null,
            )
        }
    }
    }
}
