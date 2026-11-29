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
        container.deleteDatabaseFile()
        container.open(seedJson, linksJson)
    }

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
}
