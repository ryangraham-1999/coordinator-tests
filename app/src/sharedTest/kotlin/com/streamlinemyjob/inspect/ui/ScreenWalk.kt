package com.streamlinemyjob.inspect.ui

import android.content.Context
import androidx.navigation.NavHostController
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.people.TestImportProvider
import com.streamlinemyjob.inspect.photo.FakeShot
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.DataGenerator
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.PeopleGenerator
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Random
import kotlin.random.asKotlinRandom

/**
 * The walk (designs/stage-4-home-and-theme.md 4.7): knows how to reach every route of the navigation map with generated data.
 * Test code only, built into the JVM tests and the instrumented tests.
 *
 * [prepare] resets the app with a generated seed and makes the data (stage 1's generator with dots, stage 2's photos, stage 3's people
 * and links); [reach] then navigates the [NavHostController] (`TestHooks.nav()` on a phone, the test's own controller under Robolectric)
 * to a concrete instance of one route. Every route pattern in the graph must have an entry in [routes]; [requireAll] fails with
 * `WALK_MISSING_ROUTE <route>` for one that has not, so a later stage that adds a screen and forgets the walk fails its check.
 */
object ScreenWalk {
    const val MISSING = "WALK_MISSING_ROUTE"

    /** The ids of the generated things the routes need. */
    class World(
        val vehicleId: String,
        val inspectionId: String,
        /** A finding with a dot and photos. */
        val findingId: String,
        val photoId: String,
        val personId: String,
        /** An area list (a Settings list editor). */
        val listId: String,
        val csvUri: android.net.Uri,
    )

    /** One walk entry: where to go, in the walk's order. */
    class Entry(val route: String, val name: String, val go: (NavHostController, World) -> Unit)

    /** Every route pattern of the navigation map as it is at S4.6, in walk order, with how to reach a concrete instance. */
    val routes: List<Entry> = listOf(
        // The launch screen waits for its time and then leaves; a long time keeps it on screen for the walk (4.4). `reach` puts the time back to 0.
        Entry(Routes.LAUNCH, "launch") { nav, _ -> TestHooks.launchScreenMs(LAUNCH_HOLD_MS); nav.navigate(Routes.LAUNCH) },
        Entry(Routes.HOME, "home") { _, _ -> },
        Entry(Routes.VEHICLES, "vehicles") { nav, _ -> nav.navigate(Routes.VEHICLES) },
        Entry(Routes.VEHICLE_FORM, "vehicle-form") { nav, _ -> nav.navigate(Routes.vehicleForm()) },
        Entry(Routes.VEHICLE, "vehicle") { nav, w -> nav.navigate(Routes.vehicle(w.vehicleId)) },
        Entry(Routes.INSPECTION_FORM, "inspection-form") { nav, w -> nav.navigate(Routes.inspectionForm(w.vehicleId)) },
        Entry(Routes.INSPECTION, "inspection") { nav, w -> nav.navigate(Routes.inspection(w.inspectionId)) },
        Entry(Routes.FINDING, "finding") { nav, w -> nav.navigate(Routes.finding(w.inspectionId, w.findingId)) },
        Entry(Routes.CAMERA, "camera") { nav, w -> nav.navigate(Routes.camera(w.findingId)) },
        Entry(Routes.FAST, "fast") { nav, w -> nav.navigate(Routes.fast(w.inspectionId)) },
        Entry(Routes.FAST_FINDING, "fast-finding") { nav, w -> nav.navigate(Routes.fastFinding(w.inspectionId, "INTERIOR")) },
        Entry(Routes.PHOTO, "photo") { nav, w -> nav.navigate(Routes.photo(w.photoId)) },
        Entry(Routes.SETTINGS, "settings") { nav, _ -> nav.navigate(Routes.SETTINGS) },
        Entry(Routes.THEME, "theme") { nav, _ -> nav.navigate(Routes.THEME) },
        Entry(Routes.BACKUP, "backup") { nav, _ -> nav.navigate(Routes.BACKUP) },
        Entry(Routes.INSPECTION_TYPES, "inspection-types") { nav, _ -> nav.navigate(Routes.INSPECTION_TYPES) },
        Entry(Routes.FAST_MODE_SETTINGS, "fast-mode-settings") { nav, _ -> nav.navigate(Routes.FAST_MODE_SETTINGS) },
        Entry(Routes.WORK_SHEET, "work-sheet") { nav, _ -> nav.navigate(Routes.WORK_SHEET) },
        Entry(Routes.WORK_SHEET_SETTINGS, "work-sheet-settings") { nav, _ -> nav.navigate(Routes.WORK_SHEET_SETTINGS) },
        Entry(Routes.LIST_EDITOR, "list-editor") { nav, w -> nav.navigate(Routes.listEditor(w.listId)) },
        Entry(Routes.REGION_LINKS, "region-links") { nav, _ -> nav.navigate(Routes.REGION_LINKS) },
        Entry(Routes.PHOTO_FOLDER, "photo-folder") { nav, _ -> nav.navigate(Routes.photoFolder(changing = true)) },
        Entry(Routes.PEOPLE, "people") { nav, _ -> nav.navigate(Routes.PEOPLE) },
        Entry(Routes.PERSON, "person") { nav, w -> nav.navigate(Routes.person(w.personId)) },
        Entry(Routes.PERSON_FORM, "person-form") { nav, _ -> nav.navigate(Routes.personForm()) },
        Entry(Routes.WHO_DOES_WHAT, "who-does-what") { nav, _ -> nav.navigate(Routes.WHO_DOES_WHAT) },
        Entry(Routes.IMPORT_PREVIEW, "import-preview") { nav, w -> nav.navigate(Routes.importPreview(w.csvUri)) },
    )

    /** The route patterns in [graphRoutes] that have no entry in [routes]. */
    fun missing(graphRoutes: Collection<String>): List<String> = graphRoutes.filter { r -> routes.none { it.route == r } }

    /** Fails with `WALK_MISSING_ROUTE <route>` (one line per route) if any route of the graph has no way to be reached. */
    fun requireAll(graphRoutes: Collection<String>) {
        val m = missing(graphRoutes)
        if (m.isNotEmpty()) throw AssertionError(m.joinToString("\n") { "$MISSING $it" })
    }

    /** The route patterns of the controller's graph. */
    fun graphRoutes(nav: NavHostController): List<String> = nav.graph.mapNotNull { it.route }

    /** How long the walk keeps the launch screen on screen, in milliseconds. */
    private const val LAUNCH_HOLD_MS = 3_600_000L

    /** Goes back to the home menu (the start of the walk) and then to [entry]'s route. */
    fun reach(entry: Entry, nav: NavHostController, world: World) {
        TestHooks.launchScreenMs(0)
        nav.popBackStack(Routes.HOME, false)
        entry.go(nav, world)
    }

    private val CSV = "Name,Phone,Email\nAnn Example,07700 900123,ann@example.com\nBob Test,01632 960000,\n,12,x\n"

    /**
     * Resets the app with a generated seed and makes the data. [random] decides all of it. The photo folder is the test documents
     * provider's, as the device tests use; the fake camera hands back one shot, so the camera screen has something to show.
     */
    fun prepare(context: Context, random: Random, folder: com.streamlinemyjob.inspect.photo.PhotoFolder? = null): World {
        // The database refuses work on the main thread (a Robolectric test runs on it), as it does in the app: do it on another.
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            return pool.submit<World> { make(context, random, folder) }.get()
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        } finally {
            pool.shutdown()
        }
    }

    private fun make(context: Context, random: Random, folder: com.streamlinemyjob.inspect.photo.PhotoFolder?): World {
        val app = CoordinatorApp.current
        TestDocumentsProvider.reset(context)
        TestImportProvider.reset()
        val confirmed = (com.streamlinemyjob.inspect.core.Seed.parse(SeedLoader.bundledSeed(context)) as com.streamlinemyjob.inspect.core.Seed.Valid).seed.lists.map { it.name }
        // Before the reset, so the repository the reset makes uses it. Under Robolectric the system's documents calls are not there, so the photos go to a plain directory instead
        // (`DirPhotoFolder`); the app code is not touched, only the container's lazy photo folder is replaced.
        if (folder != null) {
            val f = com.streamlinemyjob.inspect.AppContainer::class.java.getDeclaredField("photoFolder\$delegate")
            f.isAccessible = true
            f.set(app.container, lazyOf(folder))
        }
        TestHooks.reset(SeedGenerator.generate(random, confirmed))
        TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        TestHooks.setCameraPermission(true)
        TestHooks.setFreeBytes(50_000_000_000L)
        TestHooks.useFakeCamera(listOf(FakeShot(64, 48, IntArray(64 * 48) { 0xFF4488CC.toInt() })))
        val container = app.container
        val db = container.database()
        val port = RepositoryAdapter(db, container.drawing, container.photoFolder)
        Mutation.relink(random, port)
        val people = PeopleGenerator(random)
        Mutation.people(random, port, 2, people)
        val start = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        val snap = DataGenerator.generate(random, port, findings = 12, start = start, drawing = container.drawing, photos = true)
        // The finding the screens open: a copy of a generated finding that has a dot (its area, its dot), with three REAL photos
        // (the generator's photos are stand-in bytes that no decoder can show). The generated findings stay on the inspection.
        val repository = container.repository()
        val source = snap.findings.firstOrNull { it.dotX != null && it.dotY != null } ?: snap.findings.first()
        val inspection = snap.inspections.first { it.id == source.inspectionId }
        val dot = if (source.dotX != null && source.dotY != null) com.streamlinemyjob.inspect.data.Dot(source.dotX!!, source.dotY!!) else null
        val action = snap.findings.firstOrNull { it.actionValueId != null }?.let { com.streamlinemyjob.inspect.core.ActionChoice.Value(it.actionValueId!!) }
            ?: com.streamlinemyjob.inspect.core.ActionChoice.NotChosen
        val findingId = (repository.addFinding(inspection.id, source.areaValueId, source.damageValueId, action, "Walk finding", true, dot)
            as com.streamlinemyjob.inspect.data.Ok).value
        repeat(3) {
            val img = com.streamlinemyjob.inspect.testdata.ImageGenerator.smooth(640, 480, random.asKotlinRandom())
            val bitmap = android.graphics.Bitmap.createBitmap(img.pixels, img.width, img.height, android.graphics.Bitmap.Config.ARGB_8888)
            val e = com.streamlinemyjob.inspect.photo.PhotoEncoder.encode(bitmap, 0, repository.stampInfo(findingId)) as com.streamlinemyjob.inspect.photo.PhotoEncoder.Encoded
            val added = repository.addPhoto(findingId, e.bytes, e.width, e.height, e.quality, e.reduced)
            check(added is com.streamlinemyjob.inspect.data.Ok) { "addPhoto refused: $added" }
        }
        val photo = repository.photosForFinding(findingId).first()
        val areaList = snap.lists.first { it.role == Role.AREA && !it.removed }
        return World(
            vehicleId = inspection.vehicleId,
            inspectionId = inspection.id,
            findingId = findingId,
            photoId = photo.id,
            personId = snap.persons.first().id,
            listId = areaList.id,
            csvUri = TestImportProvider.putFile("walk.csv", CSV.toByteArray()),
        )
    }
}
