package com.streamlinemyjob.inspect.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Work sheet rows (designs/stage-7-work-sheet-export.md 4.2, 4.5, 6): a random check against a second, simpler computation, and worked examples 1-3. */
class WorkSheetTest {
    private val rnd: Random = TestRandom.forTest(WorkSheetTest::class.java.name)

    // ---- worked examples (ids and names are made up here; the code must not know them) ----
    private val alloys = "list-alloys"
    private val panels = "list-panels"
    private val interior = "list-interior"
    private val rules = WorkSheet.Rules(
        damageGroups = mapOf("d-scuff" to DamageGroup.POWERPOLISH, "d-chip" to DamageGroup.TOUCH_IN),
        areaRoles = mapOf(alloys to AreaRole.ALLOYS, interior to AreaRole.OFF),
    )

    private fun f(list: String, part: String, damageId: String?, damage: String?, people: List<String> = emptyList(), noAction: Boolean = false, fix: String? = null) =
        SheetFinding(list, part, damageId, damage, noAction, people, fix)

    private val example1Findings = listOf(
        f(panels, "Bonnet", "d-scuff", "Scuff", listOf("Sam Smart")),
        f(panels, "PS mirror", "d-chip", "Chip"),
        f(panels, "DSF door", "d-scratch", "Scratch", listOf("Sam Smart"), fix = "SMART repair"),
        f(panels, "PSF wing", "d-dent", "Dent", listOf("Bodyshop Ltd"), fix = "Paint (bodyshop)"),
        f(alloys, "DSF", "d-kerb", "Kerbed", listOf("Alloy Co")),
        f(alloys, "PSR", "d-kerb", "Kerbed", listOf("Alloy Co")),
        f(panels, "Windscreen", "d-crack", "Crack", noAction = true),
    )

    private fun cells(vararg e: Pair<Int, String>): List<String> =
        MutableList(WorkSheet.COLUMNS.size) { "" }.also { l -> e.forEach { (i, v) -> l[i] = v } }

    @Test
    fun theColumnsAreThePhotosThirteenInOrder() {
        assertEquals(
            listOf(
                "REG", "WORK REQUIRED FROM", "Powerpolish", "Touch In", "WORK REQUIRED FROM", "BODY WORK REQ.", "BW SENT",
                "BW COMP.", "ALLOYS REQ.", "ALLOYS SENT.", "ALLOYS Expected", "ALLOYS COMP.", "Photo Link",
            ),
            WorkSheet.COLUMNS.map { it.heading },
        )
    }

    @Test
    fun workedExample1() {
        val car = SheetCar("AB12CDE", AlloyFinish.DC, "https://example.org/folder", example1Findings)
        val row = WorkSheet.buildRow(car, rules)
        assertEquals(
            cells(
                0 to "AB12CDE", 1 to "Valet", 2 to "Bonnet scuff", 3 to "PS mirror chip",
                4 to "Sam Smart, Bodyshop Ltd", 5 to "SMART repair - Scratch - DSF door; Paint (bodyshop) - Dent - PSF wing", 8 to "DC - DSF, DC - PSR",
                12 to "https://example.org/folder",
            ),
            row.cells,
        )
        assertFalse(row.alloyFinishMissing)
    }

    @Test
    fun workedExample2() {
        val row = WorkSheet.buildRow(SheetCar("XY99ZZZ", null, null, emptyList()), rules)
        assertEquals(cells(0 to "XY99ZZZ"), row.cells)
        assertFalse(row.alloyFinishMissing)
    }

    @Test
    fun workedExample3_aNewBodyFindingChangesTheHash_aNoteDoesNot() {
        val car = SheetCar("AB12CDE", AlloyFinish.DC, null, example1Findings)
        val before = WorkSheet.buildRow(car, rules)
        val added = car.copy(findings = example1Findings + f(panels, "Rear bumper", "d-dent", "Dent", listOf("PDR Pete")))
        val after = WorkSheet.buildRow(added, rules)
        assertEquals("SMART repair - Scratch - DSF door; Paint (bodyshop) - Dent - PSF wing; Dent - Rear bumper", after.cells[5])
        assertNotEquals(before.hash, after.hash)
        // a vehicle note is not part of the input at all, so the same input gives the same hash
        assertEquals(before.hash, WorkSheet.buildRow(car.copy(), rules).hash)
    }

    @Test
    fun noFinishSetFlagsTheCarAndWritesJustTheParts() {
        val car = SheetCar("K1", null, null, listOf(f(alloys, "DSF", null, null), f(alloys, "DSF", null, null), f(alloys, "PSR", null, null)))
        val row = WorkSheet.buildRow(car, rules)
        assertEquals("DSF, PSR", row.cells[8])
        assertTrue(row.alloyFinishMissing)
    }

    @Test
    fun noActionIsLeftOffButNotChosenStaysOn() {
        val car = SheetCar("K2", null, null, listOf(f(panels, "Boot", "d-dent", "Dent", noAction = true), f(panels, "Roof", "d-dent", "Dent")))
        val row = WorkSheet.buildRow(car, rules)
        assertEquals("Dent - Roof", row.cells[5])
        assertEquals("", row.cells[4])
    }

    @Test
    fun theSortIgnoresCase() {
        val cars = listOf("b2", "A9", "a10", "B1").map { SheetCar(it, null, null, emptyList()) }
        assertEquals(listOf("a10", "A9", "B1", "b2"), WorkSheet.buildRows(cars, rules).map { it.regKey })
    }

    @Test
    fun theHashIsSha256OfTheCellsJoinedByUnitSeparator() {
        val c = listOf("a", "", "b")
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest("a\u001F\u001Fb".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, WorkSheet.hash(c))
    }

    // ---- random check against a second computation ----
    private val letters = "abcXYZ éüñ ,\"'\n;-/&<>"
    private fun word() = String(CharArray(1 + rnd.nextInt(8)) { letters[rnd.nextInt(letters.length)] }).ifBlank { "w" }

    @Test
    fun randomCarsMatchASecondSimplerComputation() {
        repeat(300) {
            val lists = List(1 + rnd.nextInt(5)) { "L$it" }
            val damages = List(1 + rnd.nextInt(6)) { "D$it" }
            val r = WorkSheet.Rules(
                damages.mapNotNull { d -> when (rnd.nextInt(3)) { 0 -> d to DamageGroup.POWERPOLISH; 1 -> d to DamageGroup.TOUCH_IN; else -> null } }.toMap(),
                lists.mapNotNull { l -> when (rnd.nextInt(3)) { 0 -> l to AreaRole.ALLOYS; 1 -> l to AreaRole.OFF; else -> null } }.toMap(),
            )
            val finish = listOf(null, AlloyFinish.DC, AlloyFinish.SIL)[rnd.nextInt(3)]
            val link = if (rnd.nextBoolean()) "https://x.example/" + word().filter { it.isLetter() } else null
            val findings = List(rnd.nextInt(12)) {
                val d = if (rnd.nextInt(5) == 0) null else damages[rnd.nextInt(damages.size)]
                SheetFinding(
                    lists[rnd.nextInt(lists.size)], word(), d, d?.let { word() }, rnd.nextInt(6) == 0,
                    List(rnd.nextInt(3)) { word() }, if (rnd.nextBoolean()) word() else null,
                )
            }
            val car = SheetCar(word().uppercase().filter { it.isLetterOrDigit() }.ifEmpty { "R" }, finish, link, findings)
            val row = WorkSheet.buildRow(car, r)

            // second computation: filter, then take each column's findings one column at a time
            val live = findings.filter { !it.noAction && r.areaRoles[it.areaListId] != AreaRole.OFF }
            val isAlloy = { x: SheetFinding -> r.areaRoles[x.areaListId] == AreaRole.ALLOYS }
            val grp = { x: SheetFinding -> if (isAlloy(x)) null else x.damageId?.let { r.damageGroups[it] } }
            fun text(x: SheetFinding) = x.partName + (x.damageName?.let { " " + it.lowercase() } ?: "")
            val pp = live.filter { !isAlloy(it) && grp(it) == DamageGroup.POWERPOLISH }.map(::text)
            val ti = live.filter { !isAlloy(it) && grp(it) == DamageGroup.TOUCH_IN }.map(::text)
            val body = live.filter { !isAlloy(it) && grp(it) == null }
            val al = live.filter(isAlloy).map { (finish?.let { f -> f.text + " - " } ?: "") + it.partName }.distinct()
            val expected = listOf(
                car.regKey, if (pp.isNotEmpty() || ti.isNotEmpty()) "Valet" else "", pp.joinToString(", "), ti.joinToString(", "),
                body.flatMap { it.fixPeople }.distinct().joinToString(", "), body.joinToString("; ") { b -> listOfNotNull(b.fixName?.takeIf { it.isNotBlank() }, b.damageName?.takeIf { it.isNotBlank() }, b.partName).joinToString(" - ") },
                "", "", al.joinToString(", "), "", "", "", link ?: "",
            )
            assertEquals("seed ${TestRandom.runSeed}", expected, row.cells)
            assertEquals(WorkSheet.COLUMNS.size, row.cells.size)
            assertEquals(finish == null && al.isNotEmpty(), row.alloyFinishMissing)
        }
    }

    @Test
    fun aScratchGoesByItsFixAndNothingElseDoes() {
        val rules = WorkSheet.Rules(emptyMap(), emptyMap(), WorkSheetSeed.FIX_GROUPS, setOf("d-scratch"))
        fun row(vararg fs: SheetFinding) = WorkSheet.buildRow(SheetCar("R1", null, null, fs.toList()), rules).cells
        val pp = row(f("l", "Bonnet", "d-scratch", "Scratch", fix = " POWERPOLISH "))
        assertEquals("Bonnet scratch", pp[2]); assertEquals("", pp[3]); assertEquals("", pp[5]); assertEquals("Valet", pp[1])
        val ti = row(f("l", "Bonnet", "d-scratch", "Scratch", fix = "Touch In"))
        assertEquals("", ti[2]); assertEquals("Bonnet scratch", ti[3]); assertEquals("", ti[5])
        // a scratch with another fix, or none, is body work; another damage with the Powerpolish fix stays body work
        assertEquals("SMART repair - Scratch - Bonnet", row(f("l", "Bonnet", "d-scratch", "Scratch", fix = "SMART repair"))[5])
        assertEquals("Scratch - Bonnet", row(f("l", "Bonnet", "d-scratch", "Scratch"))[5])
        assertEquals("Powerpolish - Dent - Roof", row(f("l", "Roof", "d-dent", "Dent", fix = "Powerpolish"))[5])
    }

    @Test
    fun scuffIsAlwaysPowerpolishAndChipAlwaysTouchInWhateverTheFix() {
        val rules = WorkSheet.Rules(mapOf("d-scuff" to DamageGroup.POWERPOLISH, "d-chip" to DamageGroup.TOUCH_IN), emptyMap())
        val cells = WorkSheet.buildRow(
            SheetCar("R1", null, null, listOf(f("l", "Bonnet", "d-scuff", "Scuff", fix = "Touch In"), f("l", "Roof", "d-chip", "Chip", fix = "Powerpolish"))), rules,
        ).cells
        assertEquals("Bonnet scuff", cells[2]); assertEquals("Roof chip", cells[3]); assertEquals("", cells[5])
    }

    @Test
    fun bodyWorkFindingsAreFixDamagePartJoinedBySemicolonsAndMissingPiecesAreLeftOut() {
        val cells = WorkSheet.buildRow(
            SheetCar("R1", null, null, listOf(
                f("l", "Rear bumper", "d-tear", "Tear", fix = "Smart repair"),
                f("l", "Bonnet", "d-dent", "Dent", fix = "Dent removal (PDR)"),
                f("l", "Roof", null, null, fix = "Bodyshop"),
                f("l", "Door", "d-crack", "Crack"),
            )),
            WorkSheet.Rules(emptyMap(), emptyMap()),
        ).cells
        assertEquals("Smart repair - Tear - Rear bumper; Dent removal (PDR) - Dent - Bonnet; Bodyshop - Roof; Crack - Door", cells[5])
    }

    @Test
    fun renamingOrAddingListsAndDamagesChangesNothingInTheCode() {
        // the same finding goes to a different column purely because the rules changed
        val x = f("any-list", "Roof", "any-damage", "Hail")
        val car = SheetCar("R1", null, null, listOf(x))
        assertEquals("Hail - Roof", WorkSheet.buildRow(car, WorkSheet.Rules(emptyMap(), emptyMap())).cells[5])
        assertEquals("Roof hail", WorkSheet.buildRow(car, WorkSheet.Rules(mapOf("any-damage" to DamageGroup.TOUCH_IN), emptyMap())).cells[3])
        assertEquals("Roof", WorkSheet.buildRow(car, WorkSheet.Rules(emptyMap(), mapOf("any-list" to AreaRole.ALLOYS))).cells[8])
        assertEquals(cells(0 to "R1"), WorkSheet.buildRow(car, WorkSheet.Rules(emptyMap(), mapOf("any-list" to AreaRole.OFF))).cells)
    }
}

class WorkSheetTextTest {
    private val t = java.time.LocalDateTime.of(2026, 12, 14, 13, 5)

    @Test
    fun theWordsAndTheFileName() {
        assertEquals("Not exported yet", WorkSheetText.state(ExportState.NotExported))
        assertEquals("Exported 14 Dec 13:05", WorkSheetText.state(ExportState.Exported(t)))
        assertEquals("Changed since exported 14 Dec", WorkSheetText.state(ExportState.Changed(t)))
        assertEquals("Work sheet 14-Dec 13-05.xlsx", WorkSheetText.fileName(t))
        assertEquals("Work sheet 03-Jan 09-07.xlsx", WorkSheetText.fileName(java.time.LocalDateTime.of(2027, 1, 3, 9, 7)))
    }

    @Test
    fun theStateDependsOnlyOnTheHash() {
        assertEquals(ExportState.NotExported, WorkSheetText.stateOf("h", null))
        assertEquals(ExportState.Exported(t), WorkSheetText.stateOf("h", t to "h"))
        assertEquals(ExportState.Changed(t), WorkSheetText.stateOf("h2", t to "h"))
        assertTrue(ExportState.NotExported.needsExport && ExportState.Changed(t).needsExport && !ExportState.Exported(t).needsExport)
    }
}

class WorkSheetLinkTest {
    @Test
    fun onlyAnHttpsAddressWithNoSpacesIsALink() {
        assertEquals("https://1drv.ms/f/s!Abc", WorkSheet.checkLink("  https://1drv.ms/f/s!Abc \n"))
        assertEquals("https://x", WorkSheet.checkLink("https://x"))
        for (bad in listOf("", "hello", "ftp://x", "http://x.example", "https://", "https:// x", "https://a b", "HTTPS://x.example", "www.x.example", "https:///x")) {
            org.junit.Assert.assertNull(bad, WorkSheet.checkLink(bad))
        }
    }
}
