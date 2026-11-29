package com.streamlinemyjob.inspect.photo

import android.content.Context
import android.net.Uri
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.data.Result

/**
 * What happens when the owner has picked a folder (designs/stage-2-camera.md 4.12): keep the app's access to it, check the folder
 * can be written by creating and deleting `.coordinator-test` (refused: `PHOTO_FOLDER_UNUSABLE`), make `.nomedia` in it if absent
 * so the Gallery leaves it alone, and save its tree URI in `app_setting.photo_folder`. A refused folder leaves the setting as it was.
 * Blocks: the caller is off the main thread. [keepAccess] is `takePersistableUriPermission(read | write)` in the app; the debug
 * build's own test provider needs none.
 */
object PhotoFolderPicker {
    fun accept(context: Context, container: AppContainer, treeUri: Uri, keepAccess: (Uri) -> Unit): Result<String> {
        try {
            keepAccess(treeUri)
        } catch (e: Exception) {
            return Refused(RepoCodes.PHOTO_FOLDER_UNUSABLE, e.javaClass.simpleName)
        }
        val folder = SafPhotoFolder(context, treeUri)
        try {
            if (!folder.isReady()) return Refused(RepoCodes.PHOTO_FOLDER_UNUSABLE, "not writable")
            folder.delete(PhotoFolder.WRITE_TEST) // the app's own marker, left by a crash if it is there
            folder.write(PhotoFolder.WRITE_TEST, ByteArray(0))
            folder.delete(PhotoFolder.WRITE_TEST)
            if (!folder.exists(PhotoFolder.NOMEDIA)) folder.write(PhotoFolder.NOMEDIA, ByteArray(0))
        } catch (e: Exception) {
            return Refused(RepoCodes.PHOTO_FOLDER_UNUSABLE, e.javaClass.simpleName)
        }
        return container.repository().setPhotoFolder(treeUri.toString())
    }
}
