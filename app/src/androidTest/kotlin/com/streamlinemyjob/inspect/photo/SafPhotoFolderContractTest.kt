package com.streamlinemyjob.inspect.photo

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.runner.RunWith

/**
 * `PhotoFolderContract` (designs/stage-2-camera.md 4.12, section 6) on the emulator, over `SafPhotoFolder` and the debug build's
 * `TestDocumentsProvider`: the same cases `DirPhotoFolderContractTest` runs under Robolectric over `DirPhotoFolder`.
 */
@RunWith(AndroidJUnit4::class)
class SafPhotoFolderContractTest : PhotoFolderContract() {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var n = 0

    @Before
    fun emptyProvider() {
        TestDocumentsProvider.reset(context)
    }

    override fun newFolder(): PhotoFolder {
        n++
        return SafPhotoFolder(context, TestDocumentsProvider.treeUri(context, sub = "contract-$n"))
    }
}
