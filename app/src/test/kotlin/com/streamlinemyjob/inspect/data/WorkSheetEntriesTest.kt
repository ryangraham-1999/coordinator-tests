package com.streamlinemyjob.inspect.data

import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.ExportState
import com.streamlinemyjob.inspect.export.WorkSheetFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.file.Files
import java.time.ZoneOffset

/** The Work sheet screen's data and file (stage 7 design 4.1, 4.4, 4.6, step d): which cars are listed, their state, "changed", and the file's age-out. */
@RunWith(RobolectricTestRunner::class)
class WorkSheetEntriesTest {
    private fun id(r: Result<String>) = (r as Ok).value

    @Test
    fun onlyCarsWithAnInspectionAreListedNewestInspectionFirstAndTheStateFollowsTheRow() {
        TestDb(ConfirmedSeed.text).use { t ->
            val a = id(t.repo.addVehicle("AB12 CDE"))
            val b = id(t.repo.addVehicle("XY99 ZZZ"))
            id(t.repo.addVehicle("NO11 INS")) // no inspection: not listed
            val ia = id(t.repo.addInspection(a, "01/11/2026", "100"))
            id(t.repo.addInspection(b, "01/12/2026", "200"))
            val first = t.repo.workSheetEntries(ZoneOffset.UTC)
            assertEquals(listOf("XY99 ZZZ", "AB12 CDE"), first.map { it.regDisplay })
            assertTrue(first.all { it.state == ExportState.NotExported && it.state.needsExport })
            // export both, the rows now equal what was exported
            val rows = t.repo.workSheetRowsFor(setOf(a, b))
            assertEquals(listOf("AB12CDE", "XY99ZZZ"), rows.map { it.second.regKey })
            assertEquals(2, (t.repo.markExported(rows.associate { it.first to it.second.hash }) as Ok).value)
            val exported = t.repo.workSheetEntries(ZoneOffset.UTC)
            assertTrue(exported.all { it.state is ExportState.Exported && !it.state.needsExport })
            // a vehicle note changes nothing on the row
            id(t.repo.addVehicleNote(a, "just a note"))
            assertTrue(t.repo.workSheetEntries(ZoneOffset.UTC).none { it.state.needsExport })
            // a finding on a: only a is "changed"
            val area = t.values().first { v -> t.lists().first { it.id == v.listId }.role == com.streamlinemyjob.inspect.core.Role.AREA && !v.removed }
            t.repo.setExportAreaRole(area.listId, null)
            id(t.repo.addFinding(ia, area.id, null, ActionChoice.NotChosen, null, true))
            val after = t.repo.workSheetEntries(ZoneOffset.UTC).associateBy { it.vehicleId }
            assertTrue(after.getValue(a).state is ExportState.Changed)
            assertTrue(after.getValue(b).state is ExportState.Exported)
            assertEquals(setOf(a), after.values.filter { it.state.needsExport }.map { it.vehicleId }.toSet())
        }
    }

    @Test
    fun aCarWithoutAnInspectionIsSkippedWhenBuildingRows() {
        TestDb(ConfirmedSeed.text).use { t ->
            val a = id(t.repo.addVehicle("AB12 CDE"))
            assertEquals(emptyList<Any>(), t.repo.workSheetRowsFor(setOf(a, "nope")))
        }
    }

    @Test
    fun filesOlderThanSevenDaysGoWhenTheScreenOpens() {
        val dir = Files.createTempDirectory("exports").toFile()
        try {
            val now = 1_800_000_000_000L
            val old = java.io.File(dir, "old.xlsx").also { it.writeText("x"); it.setLastModified(now - WorkSheetFile.MAX_AGE_MS - 1) }
            val fresh = java.io.File(dir, "fresh.xlsx").also { it.writeText("x"); it.setLastModified(now - WorkSheetFile.MAX_AGE_MS + 60_000) }
            val other = java.io.File(dir, "keep.txt").also { it.writeText("x"); it.setLastModified(0) }
            assertEquals(1, WorkSheetFile.cleanOld(dir, now))
            assertTrue(!old.exists() && fresh.exists() && other.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
