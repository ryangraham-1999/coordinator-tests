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
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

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
            // The app writes every copy as: new file, delete old, write old name, delete new file. Switching the backup on is itself a change, so a
            // second copy follows ~200 ms later, and for a few ms between "delete old" and "write old name" only the new file is there (the app reads
            // that one first, so nothing is lost). Wait out that moment instead of asserting at it.
            compose.waitLabelled("the first copy is in the folder") { backupFolder().exists(DbBackup.FILE) }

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

    /** A backup holding [cars] cars in the test folder, made by the app, then a fresh install (database gone, backup off). */
    private fun backupWithCarsThenReinstall(cars: Int) {
        TestDocumentsProvider.reset(context)
        reset()
        val regs = RegGenerator(random("${BackupScreenTest::class.qualifiedName}.existing"))
        repeat(cars) { assertTrue(container.repository().addVehicle(regs.next().typed) is Ok) }
        DbBackup.write(container.database(), java.io.File(context.cacheDir, "backup-test"), backupFolder())
        reset()
        assertEquals(0, container.vehicleCount())
        assertEquals(null, container.backupUri)
        container.backupDelayMs = 200
        TestHooks.useFolderPick(TestDocumentsProvider.treeUri(context, sub = "Backup"))
    }

    private fun carsInTheBackup(): Int {
        val found = DbBackup.find(backupFolder(), java.io.File(context.cacheDir, "backup-check"), container.database().openHelper.readableDatabase.version)
        assertTrue("a whole backup is in the folder: $found", found is DbBackup.Found.Usable)
        found as DbBackup.Found.Usable
        found.file.delete()
        return found.vehicles
    }

    /**
     * Owner's report, 11 Dec 2026: after a reinstall, picking the folder that held the backup turned the backup on and, a moment later,
     * replaced the old backup with the new install's empty records (saving the setting was itself a change). Now picking that folder
     * asks first, writes nothing while it asks (even after more changes and well past the copy delay), and "Restore it" brings it back.
     */
    @Test
    fun pickingAFolderThatAlreadyHasABackupAsksAndNeverOverwritesIt() {
        backupWithCarsThenReinstall(2)
        launchHome().use {
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "open-backup")
            compose.click("open-backup")
            compose.waitForTag("backup-pick")
            compose.click("backup-pick")
            compose.waitForTag("backup-exists-dialog")
            compose.waitForTag("backup-exists-text").assertTextContains("holds 2 cars", substring = true)
            // Changes while the question is up, and time well past the copy delay: the old backup must stay as it was.
            assertTrue(container.repository().addVehicle(RegGenerator(random("${BackupScreenTest::class.qualifiedName}.new")).next().typed) is Ok)
            Thread.sleep(container.backupDelayMs * 10)
            assertEquals("the old backup is untouched", 2, carsInTheBackup())
            assertEquals("the backup is not on yet", null, container.backupUri)

            compose.click("backup-exists-restore")
            compose.waitForTag("backup-restored").assertTextContains("Restored 2 cars from the backup.", substring = true)
            compose.waitForTag("backup-state").assertTextContains("Backup is on", substring = true)
        }
        assertEquals(2, container.vehicleCount())
        Thread.sleep(container.backupDelayMs * 10)
        assertEquals("the backup still holds the restored cars", 2, carsInTheBackup())
        assertTrue(container.turnBackupOff() is Ok)
    }

    /** "Replace it" is the only way the old backup goes: then the backup is on and holds what is in the app. "Cancel" leaves it all alone. */
    @Test
    fun replaceItIsTheOnlyWayAnOldBackupIsReplaced() {
        backupWithCarsThenReinstall(2)
        launchHome().use {
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "open-backup")
            compose.click("open-backup")
            compose.waitForTag("backup-pick")
            compose.click("backup-pick")
            compose.waitForTag("backup-exists-dialog")
            compose.click("backup-exists-cancel")
            compose.waitForNoTag("backup-exists-dialog")
            compose.waitForTag("backup-state").assertTextContains("Backup is off", substring = true)
            assertEquals(2, carsInTheBackup())

            compose.click("backup-pick")
            compose.waitForTag("backup-exists-dialog")
            compose.click("backup-exists-replace")
            // "Backup is off" is still on screen until the first copy is saved: wait for the saved line, which shows only once it is on.
            compose.waitForTag("backup-last")
            compose.waitForTag("backup-state").assertTextContains("Backup is on", substring = true)
        }
        assertEquals("the backup now holds the app's records", 0, carsInTheBackup())
        assertTrue(container.turnBackupOff() is Ok)
    }

    /** A folder with a file of the backup's name that is not a database: the question still comes, without "Restore it". */
    @Test
    fun anUnreadableBackupIsNotReplacedWithoutAsking() {
        TestDocumentsProvider.reset(context)
        reset()
        val old = ByteArray(64) { (it + 1).toByte() }
        backupFolder().write(DbBackup.FILE, old)
        container.backupDelayMs = 200
        TestHooks.useFolderPick(TestDocumentsProvider.treeUri(context, sub = "Backup"))
        launchHome().use {
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "open-backup")
            compose.click("open-backup")
            compose.waitForTag("backup-pick")
            compose.click("backup-pick")
            compose.waitForTag("backup-exists-text").assertTextContains("can't read it", substring = true)
            compose.waitLabelled("no Restore it") { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("backup-exists-restore")).fetchSemanticsNodes().isEmpty() }
            Thread.sleep(container.backupDelayMs * 10)
            val kept = backupFolder().open(DbBackup.FILE).use { it.readBytes() }
            assertEquals("the old file is untouched", old.toList(), kept.toList())
            compose.click("backup-exists-cancel")
        }
        assertEquals(null, container.backupUri)
    }
}
