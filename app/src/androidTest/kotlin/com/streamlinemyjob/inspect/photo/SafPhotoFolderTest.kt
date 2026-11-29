package com.streamlinemyjob.inspect.photo

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.testdata.FakeJpeg
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.Messages
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2.5's tests of the picked folder on the emulator (designs/stage-2-camera.md 4.12, 4.9): the write check and `.nomedia`
 * of a pick, a folder that cannot be written, `clearPhotoFolder()`, the sweep when the database opens, and the cost of
 * `list()` over 2,000 files in 100 reg folders. The system picker is not driven; `TestHooks.pickPhotoFolder` runs what the
 * picker's result runs.
 */
@RunWith(AndroidJUnit4::class)
class SafPhotoFolderTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val container get() = CoordinatorApp.current.container
    private val base get() = TestDocumentsProvider.baseDir(context)

    @Before
    fun fresh() {
        TestDocumentsProvider.reset(context)
        TestHooks.reset(SeedLoader.bundledSeed(context))
    }

    private fun filesUnder(sub: String): List<String> =
        File(base, sub).walkTopDown().filter { it.isFile }.map { it.relativeTo(File(base, sub)).path }.sorted().toList()

    @Test
    fun pickingANewFolderMakesNomediaAndSavesTheSetting() {
        val tree = TestDocumentsProvider.treeUri(context, sub = "Documents/Coordinator")
        assertNull(container.repository().photoFolder())
        assertTrue(TestHooks.pickPhotoFolder(tree) is Ok)
        assertEquals(tree.toString(), container.repository().photoFolder())
        // `.nomedia` is on disk, and only it: the write check's `.coordinator-test` is gone again.
        assertEquals(listOf(".nomedia"), filesUnder("rw/Documents/Coordinator"))
        // It is not listed (4.12), and the folder is ready.
        assertEquals(emptyList<PhotoFolder.Entry>(), container.photoFolder.list())
        assertTrue(container.photoFolder.isReady())
        // Picking the same folder again makes no second marker.
        assertTrue(TestHooks.pickPhotoFolder(tree) is Ok)
        assertEquals(listOf(".nomedia"), filesUnder("rw/Documents/Coordinator"))
    }

    @Test
    fun aFolderThatCannotBeWrittenIsRefusedWithItsTextAndTheSettingIsKept() {
        val good = TestDocumentsProvider.treeUri(context, sub = "good")
        assertTrue(TestHooks.pickPhotoFolder(good) is Ok)
        val readOnly = TestDocumentsProvider.treeUri(context, root = TestDocumentsProvider.RO)
        val result = TestHooks.pickPhotoFolder(readOnly)
        assertTrue("a read-only tree must be refused, got $result", result is Refused)
        result as Refused
        assertEquals(RepoCodes.PHOTO_FOLDER_UNUSABLE, result.code)
        assertEquals("That folder can't be used. Pick another one.", Messages.forCode(result.code, result.detail))
        assertEquals("the setting stays as it was", good.toString(), container.repository().photoFolder())
        assertFalse(SafPhotoFolder(context, readOnly).isReady())
        assertEquals("nothing was written to the read-only tree", emptyList<String>(), filesUnder("ro"))
    }

    @Test
    fun aFolderThatTheAppHasNoAccessToIsRefused() {
        val tree = TestDocumentsProvider.treeUri(context, sub = "denied")
        val result = PhotoFolderPicker.accept(context, container, tree) { throw SecurityException("no persistable permission") }
        assertTrue(result is Refused)
        assertNull(container.repository().photoFolder())
    }

    @Test
    fun clearingTheSettingLeavesTheFilesInTheProvidersDirectory() {
        val tree = TestDocumentsProvider.treeUri(context, sub = "Photos")
        TestHooks.usePhotoFolder(tree)
        val random = Random(7)
        val repository = container.repository()
        // A real photo through the Repository, then a file the app has no row for.
        val reg = RegGenerator(random).next().typed
        val vehicle = (repository.addVehicle(reg) as Ok).value
        val inspection = (repository.addInspection(vehicle, "01/10/2026", "1000") as Ok).value
        val area = repository.offeredValues(com.streamlinemyjob.inspect.core.Role.AREA).first().valueId
        val damage = repository.offeredValues(com.streamlinemyjob.inspect.core.Role.DAMAGE).first().valueId
        val finding = (repository.addFinding(inspection, area, damage, com.streamlinemyjob.inspect.core.ActionChoice.NotChosen, null, false) as Ok).value
        val photo = repository.addPhoto(finding, FakeJpeg.make(random), 100, 80, 70, false)
        assertTrue("addPhoto through the picked folder: $photo", photo is Ok)
        container.photoFolder.write("OTHER/unknown.jpg", FakeJpeg.make(random))
        val before = filesUnder("rw/Photos")
        assertEquals(2, before.size)

        TestHooks.clearPhotoFolder()

        assertNull(container.repository().photoFolder())
        assertFalse(container.photoFolder.isReady())
        assertEquals("every file is still there", before, filesUnder("rw/Photos"))
        // With no folder, a photo is refused as the design says and nothing is written.
        val refused = repository.addPhoto(finding, FakeJpeg.make(random), 100, 80, 70, false)
        assertTrue(refused is Refused && refused.code == RepoCodes.PHOTO_FOLDER_NOT_SET)
        assertEquals(before, filesUnder("rw/Photos"))
    }

    @Test
    fun theSweepWhenTheDatabaseOpensDeletesPartFilesAndNothingElse() {
        val tree = TestDocumentsProvider.treeUri(context, sub = "Photos")
        TestHooks.usePhotoFolder(tree)
        val random = Random(11)
        val dir = File(base, "rw/Photos").also { it.mkdirs() }
        File(dir, "AB12CDE").mkdirs()
        File(dir, "AB12CDE/known-or-not.jpg").writeBytes(FakeJpeg.make(random))
        File(dir, "AB12CDE/half.jpg.part").writeBytes(ByteArray(10))
        File(dir, "stray.part").writeBytes(ByteArray(10))
        File(dir, "notes.txt").writeText("not ours")
        TestHooks.reopen()
        assertEquals(listOf("AB12CDE/known-or-not.jpg", "notes.txt"), filesUnder("rw/Photos"))
    }

    @Test
    fun theSweepDoesNothingWithoutAReadyFolder() {
        File(base, "rw/Photos").mkdirs()
        File(base, "rw/Photos/stray.part").writeBytes(ByteArray(3))
        TestHooks.reopen() // no folder set
        assertEquals(listOf("stray.part"), filesUnder("rw/Photos"))
    }

    @Test
    fun listingTwoThousandFilesOverAHundredRegsIsTimed() {
        val tree = TestDocumentsProvider.treeUri(context, sub = "Big")
        val dir = File(base, "rw/Big")
        val random = Random(99)
        val bytes = ByteArray(Photos.MAX_BYTES / 100) { random.nextInt().toByte() }
        for (r in 0 until 100) {
            val sub = File(dir, "REG%03d".format(r)).also { it.mkdirs() }
            for (i in 0 until 20) File(sub, "REG%03d 2026-11-27 Area %02d 1200%02d.jpg".format(r, i, i)).writeBytes(bytes)
        }
        val folder = SafPhotoFolder(context, tree)
        val started = System.nanoTime()
        val listed = folder.list()
        val ms = (System.nanoTime() - started) / 1_000_000
        val line = "PHOTO_LIST_2000_FILES_100_REGS_MS=$ms"
        println(line)
        Log.i("S2.5", line)
        // The run's report shows only a failure's message, so the time is asserted against 4.12's 2-second line: a pass means the
        // walk is within it (no "Counting..." placeholder needed), a failure names the exact time.
        assertTrue("list() of 2,000 files over 100 regs took $ms ms, over the 2,000 ms of 4.12", ms <= 2000)
        assertEquals(2000, listed.size)
        assertEquals(2000L * bytes.size, listed.sumOf { it.length })
        assertEquals(listed.map { it.relPath }.sorted(), listed.map { it.relPath })
    }
}
