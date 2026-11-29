package com.streamlinemyjob.inspect.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.photo.PhotoFolderPicker
import kotlinx.coroutines.launch

/** The photo folder screen (designs/stage-2-camera.md 4.12): what happens after the owner picks a folder. */
class PhotoFolderViewModel(private val container: AppContainer) : ViewModel() {
    var error by mutableStateOf<String?>(null)
        private set

    fun picked(context: android.content.Context, uri: Uri?, done: () -> Unit, persist: Boolean = true) {
        if (uri == null) return // the owner left the picker without choosing
        viewModelScope.launch {
            val result = io {
                PhotoFolderPicker.accept(context.applicationContext, container, uri) {
                    if (persist) {
                        context.contentResolver.takePersistableUriPermission(
                            it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                }
            }
            when (result) {
                is Ok -> {
                    error = null
                    done()
                }
                is Refused -> error = Messages.forCode(result.code, result.detail)
            }
        }
    }
}

/**
 * Route `photo-folder`: two lines of explanation and `photo-folder-pick`, which launches the system folder picker
 * (`ActivityResultContracts.OpenDocumentTree`, starting in `Documents` where the picker allows it). [changing] is the Settings
 * "Change" case, with its extra line. [done] carries on where the owner was going.
 */
@Composable
fun PhotoFolderScreen(container: AppContainer, changing: Boolean, done: () -> Unit) {
    val vm: PhotoFolderViewModel = viewModel { PhotoFolderViewModel(container) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { vm.picked(context, it, done) }
    ScreenFrame(title = "Photo folder", modifier = Modifier.testTag("photo-folder")) {
        Text(
            "Photos are kept in a folder on your phone, so they are not lost if the app is uninstalled. " +
                "Pick or make a folder, for example Coordinator inside Documents.",
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (changing) {
            Text(
                "Photos already taken stay where they are; the app looks for them in the new folder.",
                modifier = Modifier.padding(vertical = 8.dp).testTag("photo-folder-change-note"),
            )
        }
        Button(
            onClick = {
                // The debug hook stands in for the system folder picker (the tests do not drive it); the test provider needs no kept access.
                val hook = container.folderPickOverride
                if (hook != null) vm.picked(context, hook(), done, persist = false) else picker.launch(DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Documents"))
            },
            modifier = Modifier.testTag("photo-folder-pick"),
        ) { Text("Pick folder") }
        ErrorText(vm.error)
    }
}
