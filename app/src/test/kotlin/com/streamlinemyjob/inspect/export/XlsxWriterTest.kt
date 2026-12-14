package com.streamlinemyjob.inspect.export

import com.streamlinemyjob.inspect.core.AlloyFinish
import com.streamlinemyjob.inspect.core.AreaRole
import com.streamlinemyjob.inspect.core.DamageGroup
import com.streamlinemyjob.inspect.core.SheetCar
import com.streamlinemyjob.inspect.core.SheetFinding
import com.streamlinemyjob.inspect.core.SheetRow
import com.streamlinemyjob.inspect.core.WorkSheet
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** The export file read back with Apache POI, a test-only library (designs/stage-7-work-sheet-export.md 4.4, 6). */
class XlsxWriterTest {
    private val rnd = kotlin.random.Random(System.getProperty("smj.seed")?.toLongOrNull() ?: System.currentTimeMillis())
    private val chars = "abcXYZ019 éüñ日本,\"'\n\t;-/&<>=+@#"

    private fun text(): String = String(CharArray(rnd.nextInt(0, 12)) { chars[rnd.nextInt(chars.length)] })

    private fun randomRow(): SheetRow {
        val cells = WorkSheet.COLUMNS.mapIndexed { i, _ ->
            when {
                i == 0 -> "AB" + rnd.nextInt(10, 99) + "CDE"
                i == WorkSheet.PHOTO_LINK_INDEX -> if (rnd.nextBoolean()) "https://example.org/f?a=" + rnd.nextInt(1000) + "&b=%3Cx%3E" else ""
                rnd.nextInt(3) == 0 -> ""
                else -> text()
            }
        }
        return SheetRow(cells[0], cells, false)
    }

    private fun roundTrip(rows: List<SheetRow>): XSSFWorkbook {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(rows, out)
        return XSSFWorkbook(ByteArrayInputStream(out.toByteArray()))
    }

    @Test
    fun randomRowsReadBackCellForCell() {
        repeat(30) {
            val rows = List(rnd.nextInt(0, 15)) { randomRow() }
            roundTrip(rows).use { wb ->
                val sheet = wb.getSheetAt(0)
                assertEquals(XlsxWriter.SHEET_NAME, sheet.sheetName)
                assertEquals(rows.size + 1, sheet.physicalNumberOfRows)
                for (c in WorkSheet.COLUMNS.indices) assertEquals(WorkSheet.COLUMNS[c].heading, sheet.getRow(0).getCell(c).stringCellValue)
                rows.forEachIndexed { n, row ->
                    val r = sheet.getRow(n + 1)
                    row.cells.forEachIndexed { c, expected ->
                        val cell = r?.getCell(c)
                        if (expected.isEmpty()) {
                            assertTrue("empty cell stays empty ($n,$c)", cell == null || cell.cellType == CellType.BLANK)
                        } else {
                            assertNotNull(cell)
                            assertEquals("cell ($n,$c) is text", CellType.STRING, cell!!.cellType)
                            // XML 1.0 cannot hold the other control characters; the test alphabet has none of them
                            assertEquals(expected, cell.stringCellValue)
                        }
                    }
                    val link = row.cells[WorkSheet.PHOTO_LINK_INDEX]
                    val cell = r?.getCell(WorkSheet.PHOTO_LINK_INDEX)
                    if (link.isEmpty()) assertTrue(cell == null || cell.hyperlink == null) else {
                        assertNotNull("link is a hyperlink", cell!!.hyperlink)
                        assertEquals(link, cell.hyperlink.address)
                        assertEquals(link, cell.stringCellValue)
                    }
                }
            }
        }
    }

    @Test
    fun aRegThatLooksLikeANumberStaysText() {
        val cells = WorkSheet.COLUMNS.indices.map { if (it == 0) "12345" else "" }
        roundTrip(listOf(SheetRow("12345", cells, false))).use { wb ->
            val cell = wb.getSheetAt(0).getRow(1).getCell(0)
            assertEquals(CellType.STRING, cell.cellType)
            assertEquals("12345", cell.stringCellValue)
        }
    }

    @Test
    fun headingCellsAreDarkBlueWithWhiteText() {
        roundTrip(emptyList()).use { wb ->
            for (c in WorkSheet.COLUMNS.indices) {
                val style = wb.getSheetAt(0).getRow(0).getCell(c).cellStyle as org.apache.poi.xssf.usermodel.XSSFCellStyle
                assertEquals(FillPatternType.SOLID_FOREGROUND, style.fillPattern)
                assertEquals("FF002060", style.fillForegroundXSSFColor.argbHex)
                val font = wb.getFontAt(style.fontIndex) as org.apache.poi.xssf.usermodel.XSSFFont
                assertEquals("FFFFFFFF", (font.xssfColor as XSSFColor).argbHex)
                assertTrue(style.wrapText)
                assertEquals(org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER, style.alignment)
            }
        }
    }

    @Test
    fun noLinkMeansNoRelationshipPart() {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(listOf(SheetRow("A1", WorkSheet.COLUMNS.indices.map { if (it == 0) "A1" else "" }, false)), out)
        java.util.zip.ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            val names = generateSequence { z.nextEntry }.map { it.name }.toList()
            assertTrue("[Content_Types].xml" in names)
            assertTrue("xl/worksheets/_rels/sheet1.xml.rels" !in names)
        }
    }

    /** Writes the sample file of worked examples 1 and 2 (4.5) to build/sample, for the owner to open at work (step a's done-when). */
    @Test
    fun writesTheSampleFileOfTheWorkedExamples() {
        val rules = WorkSheet.Rules(
            mapOf("d-scuff" to DamageGroup.POWERPOLISH, "d-chip" to DamageGroup.TOUCH_IN),
            mapOf("alloys" to AreaRole.ALLOYS, "interior" to AreaRole.OFF),
        )
        fun f(l: String, p: String, di: String?, d: String?, ppl: List<String> = emptyList(), no: Boolean = false) = SheetFinding(l, p, di, d, no, ppl)
        val car1 = SheetCar(
            "AB12CDE", AlloyFinish.DC, "https://example.org/photos/AB12CDE",
            listOf(
                f("panels", "Bonnet", "d-scuff", "Scuff", listOf("Sam Smart")), f("panels", "PS mirror", "d-chip", "Chip"),
                f("panels", "DSF door", "d-scratch", "Scratch", listOf("Sam Smart")), f("panels", "PSF wing", "d-dent", "Dent", listOf("Bodyshop Ltd")),
                f("alloys", "DSF", "d-kerb", "Kerbed"), f("alloys", "PSR", "d-kerb", "Kerbed"), f("panels", "Windscreen", "d-crack", "Crack", no = true),
            ),
        )
        val car2 = SheetCar("XY99ZZZ", null, null, emptyList())
        val rows = WorkSheet.buildRows(listOf(car2, car1), rules)
        val file = File("build/sample/Work sheet sample.xlsx").also { it.parentFile.mkdirs() }
        file.outputStream().use { XlsxWriter.write(rows, it) }
        XSSFWorkbook(file.inputStream()).use { assertEquals(3, it.getSheetAt(0).physicalNumberOfRows) }
    }
}
