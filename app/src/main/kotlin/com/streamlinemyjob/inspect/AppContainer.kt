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
import com.streamlinemyjob.inspect.data.DbBackup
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
        // 4.5: a finding left half made (the app was killed) leaves pending photos behind; those older than 24 hours go.
        Thread { runCatching { container.pending.cleanOld(System.currentTimeMillis()) } }.start()
    }

    companion object {
        /** The running app, for the debug build's test hooks. */
        lateinit var current: CoordinatorApp
            private set

        /**
         * True once the launch screen has been shown in this run of the app (designs/stage-4-home-and-theme.md 4.4): `MainActivity` shows it
         * only on a fresh start, so a recreated or resumed activity goes straight to the home menu. The debug build's `TestHooks.reset` clears it.
         */
        @Volatile var launchShown: Boolean = false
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

    /**
     * How long the launch screen shows, in milliseconds (stage 4 design 4.4: 1,500). The debug build's `TestHooks.launchScreenMs` sets it;
     * 0 means go straight on to the home menu (still through the `launch` route).
     */
    @Volatile var launchScreenMs: Long = com.streamlinemyjob.inspect.ui.LAUNCH_MS

    /**
     * Test seam only (never set in the app): the inspection screen adds a finding the classic way (the editor, with a dot from a tap) instead
     * of opening fast mode (stage 6 design 4.8), so the finding editor's add path stays tested. Fast mode's own tests leave it false.
     */
    @Volatile var classicAddFinding: Boolean = false

    /** The mode last given to Android's UI mode manager, so it is told again only when it changes. */
    private var nightModeApplied: com.streamlinemyjob.inspect.core.ThemeMode? = null

    /**
     * Tells Android the app's light/dark choice (`UiModeManager.setApplicationNightMode`, stage 4 design 4.4), so the next start's splash follows it.
     * The app's own colours never depend on this: they come from the stored mode.
     */
    private fun applyNightMode(mode: com.streamlinemyjob.inspect.core.ThemeMode) {
        if (nightModeApplied == mode) return
        nightModeApplied = mode
        try {
            val manager = appContext.getSystemService(android.app.UiModeManager::class.java) ?: return
            manager.setApplicationNightMode(
                when (mode) {
                    com.streamlinemyjob.inspect.core.ThemeMode.LIGHT -> android.app.UiModeManager.MODE_NIGHT_NO
                    com.streamlinemyjob.inspect.core.ThemeMode.DARK -> android.app.UiModeManager.MODE_NIGHT_YES
                    com.streamlinemyjob.inspect.core.ThemeMode.SYSTEM -> android.app.UiModeManager.MODE_NIGHT_AUTO
                },
            )
        } catch (e: RuntimeException) {
            // the splash then follows the phone, which is only the first fraction of a second
        }
    }

    private fun themeChanged(settings: com.streamlinemyjob.inspect.core.ThemeSettings) {
        themeState.set(settings)
        applyNightMode(settings.mode)
    }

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
    /** Photos taken for a finding that is not saved yet (stage 6 4.5), kept in the app's cache until Save. */
    val pending = com.streamlinemyjob.inspect.photo.PendingPhotos(java.io.File(appContext.cacheDir, "pending"))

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

    /**
     * Debug hook (stage 7 design 4.6): when set, the Work sheet screen's Make file goes here instead of to the share sheet
     * (null = the real [com.streamlinemyjob.inspect.export.AndroidFileSharer] on the screen's activity).
     */
    @Volatile var sharerOverride: com.streamlinemyjob.inspect.export.FileSharer? = null

    /** What Make file hands the file to, on a screen whose context is [context]. */
    fun sharer(context: Context): com.streamlinemyjob.inspect.export.FileSharer =
        sharerOverride ?: com.streamlinemyjob.inspect.export.AndroidFileSharer(context)

    /** Debug hook (stage 7 design 4.8): what "Paste link" reads when set, in place of the phone's clipboard (null = the real clipboard). */
    @Volatile var clipboardOverride: String? = null

    /**
     * The folder "Save photos to folder" saves into (a tree URI from the phone's folder picker), or null before one is picked. Kept on this
     * phone only (not in the database or its backup): the permission to write there belongs to this phone.
     */
    /** The app's content resolver, for "Save photos to folder". */
    val appResolver: android.content.ContentResolver get() = appContext.contentResolver

    var photoSaveFolder: String?
        get() = appContext.getSharedPreferences("photo-save", Context.MODE_PRIVATE).getString("folder", null)
        set(value) { appContext.getSharedPreferences("photo-save", Context.MODE_PRIVATE).edit().putString("folder", value).commit() }

    /** Where the car's photos are copied to be shared: `cache/share-photos/` (design 4.8). */
    val sharePhotosDir: java.io.File get() = java.io.File(appContext.cacheDir, "share-photos")

    /** Where export files are kept: `cache/exports/` (design 4.4). */
    val exportDir: java.io.File get() = com.streamlinemyjob.inspect.export.WorkSheetFile.dir(appContext.cacheDir)

    /** The phone's clock, for file names and times shown. */
    fun now(): java.time.LocalDateTime = java.time.LocalDateTime.now(clock)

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

    // ---- The backup copy of the database (DbBackup; owner's request, 1 Dec 2026) ----

    /** The picked backup folder's tree URI string, or null while the backup copy is off. Read from the database each time it opens. */
    @Volatile var backupUri: String? = null
        private set

    /** The backup folder: whichever folder [backupUri] names. */
    val backupFolder: PhotoFolder by lazy { AppPhotoFolder(appContext) { backupUri } }

    /** When the last copy was saved and when one last failed (not data about a car, so kept in a small preferences file). */
    private val backupPrefs by lazy { appContext.getSharedPreferences("backup", Context.MODE_PRIVATE) }

    /** The single thread that writes the copies, so two never run at once. */
    private val backupRunner = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "db-backup").apply { isDaemon = true }
    }
    private val backupLock = Any()
    private var pendingBackup: java.util.concurrent.ScheduledFuture<*>? = null

    /**
     * How long after a change the copy is written, in milliseconds. Changes that follow each other inside this time (a photo and its row,
     * several list edits) give one copy. Tests set it lower.
     */
    @Volatile var backupDelayMs: Long = BACKUP_DELAY_MS

    /** Where the copy is made before it goes to the folder; the app's own cache. */
    private val backupTmpDir: java.io.File get() = java.io.File(appContext.cacheDir, "backup")

    /** When the last copy was saved (epoch milliseconds), or null if none has been saved on this install. */
    fun lastBackupAt(): Long? = backupPrefs.getLong(LAST_OK, 0L).takeIf { it > 0L }

    /** True when the last try to save a copy failed (the folder could not be reached or written). */
    fun lastBackupFailed(): Boolean = backupPrefs.getLong(LAST_FAILED, 0L) > backupPrefs.getLong(LAST_OK, 0L)

    /** Whether the home screen still offers to restore from a backup (a fresh install, until the owner restores or says no). */
    fun restoreOfferWanted(): Boolean = !backupPrefs.getBoolean(OFFER_DONE, false)

    /** Forgets when copies were saved or failed (the debug build's test reset). */
    fun forgetBackupTimes() {
        backupPrefs.edit().remove(LAST_OK).remove(LAST_FAILED).apply()
    }

    /** The owner restored or said "No thanks": the home screen stops offering. The debug build's test reset sets it too. */
    fun restoreOfferDone(done: Boolean = true) {
        backupPrefs.edit().putBoolean(OFFER_DONE, done).apply()
    }

    /** How many cars the open database holds. */
    fun vehicleCount(): Int = database().openHelper.readableDatabase.query("SELECT COUNT(*) FROM vehicle").use { it.moveToFirst(); it.getInt(0) }

    /** Called on every change to the database (Room's invalidation tracker): writes a copy [backupDelayMs] after the last change. */
    private fun backupSoon() {
        if (backupUri == null) return
        synchronized(backupLock) {
            pendingBackup?.cancel(false)
            pendingBackup = backupRunner.schedule({ backupNow() }, backupDelayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    private fun cancelPendingBackup() {
        synchronized(backupLock) {
            pendingBackup?.cancel(false)
            pendingBackup = null
        }
    }

    /**
     * Writes a copy of the open database into the backup folder now, if the backup is on. Returns true when a copy was saved. A folder
     * that cannot be reached is recorded ([lastBackupFailed]) and tried again on the next change. Never opens the database itself.
     */
    @Synchronized
    fun backupNow(): Boolean {
        val current = db ?: return false
        if (backupUri == null) return false
        return try {
            if (!backupFolder.isReady()) throw java.io.IOException("the backup folder cannot be reached")
            DbBackup.write(current, backupTmpDir, backupFolder)
            backupPrefs.edit().putLong(LAST_OK, System.currentTimeMillis()).apply()
            true
        } catch (e: Exception) {
            backupPrefs.edit().putLong(LAST_FAILED, System.currentTimeMillis()).apply()
            false
        }
    }

    /**
     * Turns the backup copy on in the folder [treeUri]: keeps the app's access to it ([keepAccess]), checks the folder can be written,
     * saves the setting and writes the first copy at once. A folder that cannot be used leaves the setting as it was.
     *
     * A folder that already holds a backup is never taken over silently (owner's report, 11 Dec 2026: picking the folder after a
     * reinstall replaced the old backup with the new, empty records a moment later, because saving the setting is itself a change).
     * Unless [replace] is true, such a folder is refused with [RepoCodes.BACKUP_EXISTS] and nothing is saved, so nothing can write
     * into it; the detail is the number of cars that backup holds, or "unreadable". The screen then asks: restore it, or replace it.
     */
    fun turnBackupOn(
        treeUri: android.net.Uri,
        keepAccess: (android.net.Uri) -> Unit,
        replace: Boolean = false,
    ): com.streamlinemyjob.inspect.data.Result<String> {
        val codes = com.streamlinemyjob.inspect.data.RepoCodes
        try {
            keepAccess(treeUri)
            val folder = com.streamlinemyjob.inspect.photo.SafPhotoFolder(appContext, treeUri)
            if (!folder.isReady()) return com.streamlinemyjob.inspect.data.Refused(codes.PHOTO_FOLDER_UNUSABLE, "not writable")
            folder.delete(PhotoFolder.WRITE_TEST)
            folder.write(PhotoFolder.WRITE_TEST, ByteArray(0))
            folder.delete(PhotoFolder.WRITE_TEST)
            val hasBackup = folder.exists(DbBackup.FILE) || folder.exists(DbBackup.NEW_FILE)
            if (hasBackup && !replace) {
                val version = database().openHelper.readableDatabase.version
                val found = DbBackup.find(folder, backupTmpDir, version)
                val detail = if (found is DbBackup.Found.Usable) {
                    found.file.delete()
                    found.vehicles.toString()
                } else {
                    BACKUP_UNREADABLE
                }
                return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_EXISTS, detail)
            }
        } catch (e: Exception) {
            return com.streamlinemyjob.inspect.data.Refused(codes.PHOTO_FOLDER_UNUSABLE, e.javaClass.simpleName)
        }
        val saved = repository().setBackupFolder(treeUri.toString())
        if (saved !is com.streamlinemyjob.inspect.data.Ok) return saved
        backupUri = treeUri.toString()
        cancelPendingBackup()
        if (!backupNow()) return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_WRITE, "first copy")
        return saved
    }

    /** Turns the backup copy off. The copy already in the folder stays there. */
    fun turnBackupOff(): com.streamlinemyjob.inspect.data.Result<String> {
        val result = repository().clearBackupFolder()
        if (result is com.streamlinemyjob.inspect.data.Ok) {
            backupUri = null
            cancelPendingBackup()
        }
        return result
    }

    /**
     * Replaces every record in the app with the backup copy in the folder [treeUri] (after a reinstall, or from Settings). Keeps the app's
     * access to the folder, looks for a whole copy this version of the app can open, puts it in place of the database and opens it (Room
     * upgrades a copy made by an older version). If the copy does not open, the database from before is put back. On success the backup
     * stays on, in that folder. Returns how many cars the copy holds.
     */
    @Synchronized
    fun restoreFrom(treeUri: android.net.Uri, keepAccess: (android.net.Uri) -> Unit): com.streamlinemyjob.inspect.data.Result<Int> {
        val codes = com.streamlinemyjob.inspect.data.RepoCodes
        val folder = try {
            keepAccess(treeUri)
            com.streamlinemyjob.inspect.photo.SafPhotoFolder(appContext, treeUri)
        } catch (e: Exception) {
            return com.streamlinemyjob.inspect.data.Refused(codes.PHOTO_FOLDER_UNUSABLE, e.javaClass.simpleName)
        }
        val version = database().openHelper.readableDatabase.version
        val found = try {
            DbBackup.find(folder, backupTmpDir, version)
        } catch (e: Exception) {
            return com.streamlinemyjob.inspect.data.Refused(codes.PHOTO_FOLDER_UNUSABLE, e.javaClass.simpleName)
        }
        val usable = when (found) {
            is DbBackup.Found.Usable -> found
            is DbBackup.Found.TooNew -> return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_TOO_NEW, "${found.version}")
            is DbBackup.Found.Damaged -> return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_DAMAGED, found.reason)
            DbBackup.Found.None -> return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_NONE, "")
        }
        cancelPendingBackup()
        val dbFile = appContext.getDatabasePath(AppDatabase.FILE_NAME)
        close()
        try {
            DbBackup.install(usable.file, dbFile)
        } catch (e: Exception) {
            open(SeedLoader.bundledSeed(appContext))
            return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_DAMAGED, "could not put it in place: ${DbBackup.describe(e)}")
        } finally {
            usable.file.delete()
        }
        try {
            open(SeedLoader.bundledSeed(appContext))
        } catch (e: Exception) {
            close()
            DbBackup.putBack(dbFile)
            open(SeedLoader.bundledSeed(appContext))
            // The copy is a whole database but this version of the app could not open it (an upgrade or a check failed).
            val cause = generateSequence(e as Throwable) { it.cause }.last()
            val why = if (cause === e) DbBackup.describe(e) else "${DbBackup.describe(e)} / ${DbBackup.describe(cause)}"
            return com.streamlinemyjob.inspect.data.Refused(codes.BACKUP_WONT_OPEN, "version ${usable.version}: $why")
        }
        DbBackup.dropKept(dbFile)
        repository().setBackupFolder(treeUri.toString())
        backupUri = treeUri.toString()
        restoreOfferDone()
        return com.streamlinemyjob.inspect.data.Ok(usable.vehicles)
    }

    /** Free space in the photo folder's volume, or the hook's figure. */
    fun freeBytes(): Long = freeBytesOverride ?: photoFolder.freeBytes()

    /** The open database, opened and seeded from the bundled seed if it is not open. */
    @Synchronized
    fun database(): AppDatabase = db ?: open(SeedLoader.bundledSeed(appContext))

    /** The repository over [database]. */
    @Synchronized
    fun repository(): Repository {
        val current = database()
        return repo ?: Repository(current, clock, drawing, photoFolder, themeDir, ::themeChanged).also { repo = it }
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
        backupUri = opened.appSettingDao().get(AppSetting.BACKUP_FOLDER)
        // Every change to any table asks for a fresh backup copy (it is written only while the backup is on).
        opened.invalidationTracker.addObserver(object : androidx.room.InvalidationTracker.Observer(DbBackup.TABLES) {
            override fun onInvalidated(tables: Set<String>) {
                if (db === opened) backupSoon()
            }
        })
        themeChanged(com.streamlinemyjob.inspect.core.ThemeSettings.from(opened.appSettingDao().all().associate { it.key to it.value }).settings)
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
        cancelPendingBackup()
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

    companion object {
        /** [turnBackupOn]'s detail for a folder whose backup this app cannot read. */
        const val BACKUP_UNREADABLE = "unreadable"
        private const val BACKUP_DELAY_MS = 2_000L
        private const val LAST_OK = "last_ok"
        private const val LAST_FAILED = "last_failed"
        private const val OFFER_DONE = "restore_offer_done"
    }
}
