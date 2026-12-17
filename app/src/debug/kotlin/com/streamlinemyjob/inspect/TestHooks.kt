package com.streamlinemyjob.inspect

/**
 * Test hooks (designs/stage-1-foundation.md 4.16). In the `debug` source set only, so the release
 * build has none. The instrumented tests call them, never from the main thread.
 */
object TestHooks {
    private val container: AppContainer
        get() = CoordinatorApp.current.container

    /**
     * Closes the database, deletes `smj.db`, and creates it again seeded from [seedJson], with the region
     * links loaded from [linksJson] (the bundled link file when not given; 4.26).
     */
    fun reset(seedJson: String, linksJson: String? = null) {
        useRealCamera()
        setFreeBytes(null)
        setCameraPermission(null)
        useGalleryPicks(null)
        useFolderPick(null)
        container.outsideOverride = null
        container.sharerOverride = null
        container.clipboardOverride = null
        useCsvPick(null)
        useContactPick(null)
        useLogoPick(null)
        launchScreenMs(0)
        CoordinatorApp.launchShown = false
        com.streamlinemyjob.inspect.people.TestImportProvider.reset()
        container.hints.reset()
        container.liftCount = 0
        container.themeDir.deleteRecursively()
        container.deleteDatabaseFile()
        container.open(seedJson, linksJson)
        // The restore offer on the home menu is for a real fresh install; the tests that want it turn it back on (useRestoreOffer).
        container.restoreOfferDone(true)
        container.forgetBackupTimes()
        container.backupDelayMs = 2_000L
    }

    /** Shows the home menu's restore offer again (as on a fresh install), or hides it. */
    fun useRestoreOffer(wanted: Boolean) {
        container.restoreOfferDone(!wanted)
    }

    /**
     * Writes the theme's rows straight into `app_setting` and sets the state every screen reads (designs/stage-4-home-and-theme.md 4.10), for
     * tests that need a theme without the Theme screen. Any theme row not in [settings] is deleted first. Not from the main thread.
     */
    fun setTheme(settings: com.streamlinemyjob.inspect.core.ThemeSettings) {
        val dao = container.database().appSettingDao()
        com.streamlinemyjob.inspect.core.ThemeSettings.KEYS.forEach { dao.delete(it) }
        com.streamlinemyjob.inspect.core.ThemeSettings.toRows(settings).forEach { (k, v) -> dao.set(com.streamlinemyjob.inspect.data.AppSetting(k, v)) }
        container.themeState.set(settings)
    }

    /** Makes the Theme screen's "Pick logo" take [uri] as what the photo picker returned (stage 4 design 4.3), without the system picker; null puts the real picker back. */
    fun useLogoPick(uri: android.net.Uri?) {
        container.logoPickOverride = uri?.let { u -> { u } }
    }

    /**
     * Sets how long the launch screen shows on the next start, in milliseconds (designs/stage-4-home-and-theme.md 4.4, 4.10). 0 goes straight on to the home menu, still
     * through the `launch` route. [reset] sets it back to 0 (and clears "the launch screen has been shown"), so every test starts on home without waiting.
     */
    fun launchScreenMs(ms: Long) {
        container.launchScreenMs = ms
    }

    /** The running app's [androidx.navigation.NavHostController], for the screen walk (designs/stage-4-home-and-theme.md 4.10); null while no navigation is composed. */
    fun nav(): androidx.navigation.NavHostController? = com.streamlinemyjob.inspect.ui.NavHook.current

    /** Closes the database and opens it again from its file. */
    fun reopen() {
        val c = container
        c.close()
        c.database()
    }

    /** Sets the photo folder to [treeUri], a tree of `TestDocumentsProvider`, without the picker (4.9). */
    fun usePhotoFolder(treeUri: android.net.Uri) {
        val result = container.repository().setPhotoFolder(treeUri.toString())
        check(result is com.streamlinemyjob.inspect.data.Ok) { "usePhotoFolder refused: $result" }
    }

    /** Unsets the photo folder (4.9). The files already in it stay where they are. */
    fun clearPhotoFolder() {
        val result = container.repository().clearPhotoFolder()
        check(result is com.streamlinemyjob.inspect.data.Ok) { "clearPhotoFolder refused: $result" }
    }

    /**
     * What happens after the folder picker returns [treeUri] (4.12: the write check, `.nomedia`, saving the setting), without the
     * system picker, which the tests do not drive. The test provider needs no persisted access, so none is taken.
     */
    fun pickPhotoFolder(treeUri: android.net.Uri): com.streamlinemyjob.inspect.data.Result<String> =
        com.streamlinemyjob.inspect.photo.PhotoFolderPicker.accept(CoordinatorApp.current, container, treeUri) {}

    /** Swaps the camera screen's source for a fake that hands back [shots] in turn (4.9). */
    fun useFakeCamera(shots: List<com.streamlinemyjob.inspect.photo.FakeShot>) {
        container.cameraSource = { com.streamlinemyjob.inspect.photo.FakeCameraSource(shots) }
    }

    /** Puts CameraX back (4.9). */
    fun useRealCamera() {
        container.cameraSource = { com.streamlinemyjob.inspect.photo.CameraXSource(CoordinatorApp.current) }
    }

    /** Overrides the free space the camera screen sees (null = the folder's real figure) (4.9). */
    fun setFreeBytes(bytes: Long?) {
        container.freeBytesOverride = bytes
    }

    /** Makes the camera permission read as granted or not granted without the system dialog (null = ask the system, 4.7). The tests cannot drive that dialog. */
    fun setCameraPermission(granted: Boolean?) {
        container.cameraPermissionOverride = granted
    }

    /**
     * Makes "Add from gallery" take [uris] as what the picker returned, without the system picker, which the tests do not drive (4.7a, 4.9);
     * null puts the real picker back.
     */
    fun useGalleryPicks(uris: List<android.net.Uri>?) {
        container.galleryPickOverride = uris?.let { list -> { list } }
    }

    /** Makes "Pick folder" take [treeUri] without the system folder picker, which the tests do not drive (4.12); null puts the real picker back. */
    fun useFolderPick(treeUri: android.net.Uri?) {
        container.folderPickOverride = treeUri?.let { tree -> { tree } }
    }

    /** Work sheet export (stage 7 design 6): Make file goes to a recorder that "picks an app" at once when [picks] is true, and never when false (the owner backed out). */
    fun recordShare(picks: Boolean = true) {
        container.sharerOverride = com.streamlinemyjob.inspect.export.RecordingSharer(picks)
    }

    /** What "Paste link" reads instead of the phone's clipboard (stage 7 design 4.8). */
    fun setClipboard(text: String?) {
        container.clipboardOverride = text
    }

    /** The "Open in Excel" requests since [recordShare]: (app, file), oldest first. */
    fun openedFiles(): List<Pair<String, java.io.File>> = (container.sharerOverride as? com.streamlinemyjob.inspect.export.RecordingSharer)?.opened.orEmpty()

    /** The files handed to the share sheet since [recordShare], oldest first. */
    fun sharedFiles(): List<java.io.File> = (container.sharerOverride as? com.streamlinemyjob.inspect.export.RecordingSharer)?.files.orEmpty()

    /** Makes Call, Text and Email record their requests instead of starting another app (4.10). Starts a new, empty record. */
    fun recordOutside() {
        container.outsideOverride = com.streamlinemyjob.inspect.people.RecordingOutside()
    }

    /** The recorded `(action, data)` pairs, oldest first (4.10); empty when [recordOutside] was not called. */
    fun outsideRequests(): List<Pair<String, String>> =
        (container.outsideOverride as? com.streamlinemyjob.inspect.people.RecordingOutside)?.requests.orEmpty()

    /** Makes the recorder answer false (no app can do that) or true again (4.10). */
    fun outsideFails(fails: Boolean) {
        (container.outsideOverride as? com.streamlinemyjob.inspect.people.RecordingOutside)?.fails = fails
    }

    /** Makes "From a CSV file" take [uri] as what the file picker returned, without the system picker, which the tests do not drive (4.9, 4.10); null puts the real picker back. */
    fun useCsvPick(uri: android.net.Uri?) {
        container.csvPickOverride = uri?.let { u -> { u } }
    }

    /** Makes "From contacts" take [uri] as what the contact picker returned (4.7, 4.10); null puts the real picker back. */
    fun useContactPick(uri: android.net.Uri?) {
        container.contactPickOverride = uri?.let { u -> { u } }
    }
}
