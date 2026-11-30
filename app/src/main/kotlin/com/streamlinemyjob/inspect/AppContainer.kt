package com.streamlinemyjob.inspect

import android.app.Application
import android.content.Context
import com.streamlinemyjob.inspect.core.Drawing
import com.streamlinemyjob.inspect.data.AppDatabase
import com.streamlinemyjob.inspect.data.AppSetting
import com.streamlinemyjob.inspect.photo.AppPhotoFolder
import com.streamlinemyjob.inspect.photo.CameraSource
import com.streamlinemyjob.inspect.photo.CameraXSource
import com.streamlinemyjob.inspect.photo.PhotoFolder
import com.streamlinemyjob.inspect.data.BundledDrawing
import com.streamlinemyjob.inspect.data.RegionLinkLoader
import com.streamlinemyjob.inspect.data.Repository
import com.streamlinemyjob.inspect.data.SeedLoader
import java.time.Clock

/** The app's `Application`: it creates the [AppContainer] (designs/stage-1-foundation.md 4.16). */
class CoordinatorApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        current = this
    }

    companion object {
        /** The running app, for the debug build's test hooks. */
        lateinit var current: CoordinatorApp
            private set
    }
}

/**
 * Manual dependency wiring, no Hilt (designs/stage-1-foundation.md 3, 4.16). Holds the database
 * (`smj.db`) and the [Repository] over it. The database is opened and, if it has no lists, seeded
 * from the bundled confirmed seed on first use; then [RegionLinkLoader] adds any missing region links
 * (4.23) from the bundled link file. Every call may touch the database, so the screens
 * call it off the main thread.
 */
class AppContainer(context: Context, private val clock: Clock = Clock.systemDefaultZone()) {
    private val appContext: Context = context.applicationContext
    private var db: AppDatabase? = null
    private var repo: Repository? = null

    /** The theme every screen reads (stage 4 design 4.2, 4.5); the Repository's theme calls and [open] set it. */
    val themeState: com.streamlinemyjob.inspect.ui.theme.ThemeState = com.streamlinemyjob.inspect.ui.theme.ThemeState()

    /** The logo file's keeper (stage 4 design 4.3). */
    val logoStore: com.streamlinemyjob.inspect.theme.LogoStore by lazy {
        com.streamlinemyjob.inspect.theme.LogoStore(themeDir, appContext.contentResolver, ::repository)
    }

    /** Debug only: what the next "Pick logo" returns instead of the system photo picker (`TestHooks.useLogoPick`); null means the real picker. */
    @Volatile var logoPickOverride: (() -> android.net.Uri?)? = null

    /** `filesDir/theme/`: where the logo file lives (stage 4 design 4.3). */
    val themeDir: java.io.File get() = java.io.File(appContext.filesDir, "theme")

    /** The bundled drawing (4.20), read once. */
    val drawing: Drawing by lazy { BundledDrawing.parseDrawing(BundledDrawing.drawingText(appContext)) }

    /** The photo folder (4.12): the folder named by the saved setting, read on every call. */
    val photoFolder: PhotoFolder by lazy { AppPhotoFolder(appContext) { database().appSettingDao().get(AppSetting.PHOTO_FOLDER) } }

    /** What the camera screen takes shots from (4.9): CameraX; the debug build's test hooks swap in a fake. */
    @Volatile var cameraSource: () -> CameraSource = { CameraXSource(appContext) }

    /** Debug hooks (4.9): free space as the camera screen sees it (null = the folder's real figure), and whether the camera permission is granted (null = ask the system). */
    @Volatile var freeBytesOverride: Long? = null
    @Volatile var cameraPermissionOverride: Boolean? = null

    /** Debug hook (4.7a, 4.9): what the gallery picker "returns" when set, so the tests need not drive the system picker (null = the real picker). */
    /** One-line hints and how often they were shown. */
    val hints: com.streamlinemyjob.inspect.photo.HintStore by lazy { com.streamlinemyjob.inspect.photo.HintStore(appContext) }

    /** How many times a held photo has been picked up for a move (the buzz and lift); tests read it. */
    @Volatile var liftCount: Int = 0

    /** Debug hook (4.12): the tree the folder screen "picks" when set, in place of the system folder picker (null = the real picker). */
    @Volatile var folderPickOverride: (() -> android.net.Uri)? = null

    /**
     * Debug hook (stage 3 design 4.8, 4.10): when set, the phone book's Call, Text and Email go here instead of to another app
     * (null = the real [com.streamlinemyjob.inspect.people.AndroidOutside] on the screen's activity).
     */
    @Volatile var outsideOverride: com.streamlinemyjob.inspect.people.Outside? = null

    /** What Call, Text and Email use on a screen whose context is [context]. */
    fun outside(context: Context): com.streamlinemyjob.inspect.people.Outside =
        outsideOverride ?: com.streamlinemyjob.inspect.people.AndroidOutside(context)

    /**
     * Debug hooks (stage 3 design 4.7, 4.10): the Uri the CSV file picker / the contact picker "returns" when set, so the tests need not
     * drive the system pickers (null = the real picker). A hook that returns null stands for a picker that was cancelled.
     */
    @Volatile var csvPickOverride: (() -> android.net.Uri?)? = null
    @Volatile var contactPickOverride: (() -> android.net.Uri?)? = null

    @Volatile var galleryPickOverride: (() -> List<android.net.Uri>)? = null

    /** Free space in the photo folder's volume, or the hook's figure. */
    fun freeBytes(): Long = freeBytesOverride ?: photoFolder.freeBytes()

    /** The open database, opened and seeded from the bundled seed if it is not open. */
    @Synchronized
    fun database(): AppDatabase = db ?: open(SeedLoader.bundledSeed(appContext))

    /** The repository over [database]. */
    @Synchronized
    fun repository(): Repository {
        val current = database()
        return repo ?: Repository(current, clock, drawing, photoFolder, themeDir, themeState::set).also { repo = it }
    }

    /**
     * Opens the database from its file and loads [seedText] into it if it has no lists, then runs the
     * region-link loader with [linksText] (the bundled link file when null). Used on first use and by the
     * debug build's test hooks.
     */
    @Synchronized
    fun open(seedText: String, linksText: String? = null): AppDatabase {
        close()
        val opened = AppDatabase.build(appContext)
        SeedLoader.loadIfEmpty(opened, seedText)
        // The bundled link file belongs to the bundled seed; a link file that was handed in (the debug build's test hooks,
        // 4.26) belongs to the seed that was handed in with it.
        val links = if (linksText == null) {
            BundledDrawing.parseLinks(BundledDrawing.linksText(appContext), SeedLoader.bundledSeed(appContext), drawing)
        } else {
            BundledDrawing.parseLinks(linksText, seedText, drawing)
        }
        RegionLinkLoader.run(opened, drawing, links)
        db = opened
        repo = null
        themeState.set(com.streamlinemyjob.inspect.core.ThemeSettings.from(opened.appSettingDao().all().associate { it.key to it.value }).settings)
        sweepParts()
        return opened
    }

    /**
     * The sweep (4.6), run once each time the database opens, if the photo folder is ready: deletes the app's own `.part`
     * leftovers and nothing else. Nothing is shown; a folder that cannot be reached is left for the next time.
     */
    private fun sweepParts() {
        try {
            if (photoFolder.isReady()) photoFolder.sweepParts()
        } catch (e: Exception) {
            // not ready or not reachable now: nothing to sweep
        }
    }

    /** Closes the database if it is open; the next [database] call opens it again from its file. */
    @Synchronized
    fun close() {
        db?.close()
        db = null
        repo = null
    }

    /** Closes the database and deletes its file. */
    @Synchronized
    fun deleteDatabaseFile() {
        close()
        appContext.deleteDatabase(AppDatabase.FILE_NAME)
    }
}
