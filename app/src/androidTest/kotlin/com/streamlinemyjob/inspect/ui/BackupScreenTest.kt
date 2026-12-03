package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.data.DbBackup
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.photo.SafPhotoFolder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The backup copy on the phone (owner's request, 1 Dec 2026): turned on from Settings it writes a copy at once and again after a change;
 * after a simulated uninstall and reinstall (the database deleted, the folder kept) the home menu offers to restore, and the restore brings
 * the cars back with the backup still on. "No thanks" hides the offer for good. The system folder picker is stood in for by the test hook.
 */
@RunWith(AndroidJUnit4::class)
class BackupScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun backupFolder() = SafPhotoFolder(context, TestDocumentsProvider.treeUri(context, sub = "Backup"))

    @Test
    fun aCopyIsKeptAfterEveryChangeAndRestoredAfterAReinstall() {
        val random = random("${BackupScreenTest::class.qualifiedName}.restore")
        TestDocumentsProvider.reset(context)
        reset()
        container.backupDelayMs = 200
        val tree = TestDocumentsProvider.treeUri(context, sub = "Backup")
        TestHooks.useFolderPick(tree)
        val regs = RegGenerator(random)
        val first = regs.next().typed
        val second = regs.next().typed
        launchHome().use {
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "open-backup")
            compose.click("open-backup")
            compose.waitForTag("backup-pick")
            compose.click("backup-pick")
            compose.waitForTag("backup-last")
            compose.waitForTag("backup-state").assertTextContains("Backup is on", substring = true)
            assertTrue("the first copy is in the folder", backupFolder().exists(DbBackup.FILE))

            // A change: the copy follows it within a moment.
            val saved = container.lastBackupAt()
            assertNotNull(saved)
            assertTrue(container.repository().addVehicle(first) is Ok)
            assertTrue(container.repository().addVehicle(second) is Ok)
            compose.waitLabelled("a copy after the change") { (container.lastBackupAt() ?: 0L) > saved!! }
            assertFalse(backupFolder().exists(DbBackup.NEW_FILE))
        }

        // Uninstall and reinstall: the app's database is gone, the folder stays; the app is fresh, so it offers to restore.
        reset()
        TestHooks.useRestoreOffer(true)
        TestHooks.useFolderPick(tree)
        assertEquals(0, container.vehicleCount())
        assertEquals(null, container.backupUri)
        launchHome().use {
            compose.waitForTag("restore-offer")
            compose.click("restore-offer-yes")
            compose.waitForTag("backup-restore")
            compose.click("backup-restore")
            compose.waitForTag("backup-restored").assertTextContains("Restored 2 cars from the backup.", substring = true)
            compose.waitForTag("backup-state").assertTextContains("Backup is on", substring = true)
        }
        val regsNow = container.repository().searchVehicles("").map { it.regDisplay }
        assertEquals(2, container.vehicleCount())
        assertEquals(tree.toString(), container.backupUri)
        assertFalse(container.restoreOfferWanted())
        assertTrue("restored cars $regsNow", regsNow.size == 2)
    }

    @Test
    fun noThanksHidesTheOfferForGood() {
        TestDocumentsProvider.reset(context)
        reset()
        TestHooks.useRestoreOffer(true)
        launchHome().use {
            compose.waitForTag("restore-offer")
            compose.click("restore-offer-no")
            compose.waitForNoTag("restore-offer")
        }
        assertFalse(container.restoreOfferWanted())
        launchHome().use {
            compose.waitForTag("home-tile:settings")
            compose.waitLabelled("no offer") { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("restore-offer")).fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test
    fun pickingAFolderThatAlreadyHasABackupDoesNotOverwriteIt() {
        TestDocumentsProvider.reset(context)
        reset()
        val old = ByteArray(64) { (it + 1).toByte() }
        backupFolder().write(DbBackup.FILE, old)
        TestHooks.useFolderPick(TestDocumentsProvider.treeUri(context, sub = "Backup"))
        launchHome().use {
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "open-backup")
            compose.click("open-backup")
            compose.waitForTag("backup-pick")
            compose.click("backup-pick")
            compose.waitForTag("backup-state").assertTextContains("Backup is on", substring = true)
            val kept = backupFolder().open(DbBackup.FILE).use { it.readBytes() }
            assertEquals("the old backup is untouched", old.toList(), kept.toList())
            // Leave nothing running that could write into the shared test folder during the next test.
            assertTrue(container.turnBackupOff() is Ok)
        }
    }
}
