package com.streamlinemyjob.inspect.export

import com.streamlinemyjob.inspect.core.SheetRow
import com.streamlinemyjob.inspect.core.WorkSheet
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A small .xlsx writer for the work sheet export (designs/stage-7-work-sheet-export.md 4.4): one sheet named
 * "Work sheet", a styled heading row, one row per car, text as inline strings, the photo link as a hyperlink
 * cell. A hand-written zip of fixed SpreadsheetML parts; no library ships in the app. Empty cells are not written.
 */
object XlsxWriter {
    const val SHEET_NAME = "Work sheet"
    const val HEADING_FILL_RGB = "002060"

    private const val STYLE_HEADING = 1
    private const val STYLE_LINK = 2

    /** Widths in characters: about 12, A about 10, M (the link) about 40 (4.2). */
    private fun width(index: Int): Int = when (index) {
        0 -> 10
        WorkSheet.PHOTO_LINK_INDEX -> 40
        else -> 12
    }

    fun write(rows: List<SheetRow>, out: OutputStream) {
        val links = ArrayList<String>() // target of rId(n+1)
        val sheet = sheetXml(rows, links)
        ZipOutputStream(out).use { zip ->
            fun part(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            part("[Content_Types].xml", CONTENT_TYPES)
            part("_rels/.rels", ROOT_RELS)
            part("xl/workbook.xml", WORKBOOK)
            part("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            part("xl/styles.xml", STYLES)
            part("xl/worksheets/sheet1.xml", sheet)
            if (links.isNotEmpty()) part("xl/worksheets/_rels/sheet1.xml.rels", sheetRels(links))
        }
    }

    private fun colName(i: Int): String = ('A' + i).toString() // 13 columns, A to M

    private fun sheetXml(rows: List<SheetRow>, links: MutableList<String>): String {
        val sb = StringBuilder()
        sb.append(XML_HEAD)
        sb.append("""<worksheet xmlns="$NS_MAIN" xmlns:r="$NS_REL">""")
        sb.append("""<sheetFormatPr defaultRowHeight="15"/>""")
        sb.append("<cols>")
        for (i in WorkSheet.COLUMNS.indices) {
            sb.append("""<col min="${i + 1}" max="${i + 1}" width="${width(i) + 0.7}" customWidth="1"/>""")
        }
        sb.append("</cols><sheetData>")
        sb.append("""<row r="1" ht="48" customHeight="1">""")
        WorkSheet.COLUMNS.forEachIndexed { i, c -> sb.append(textCell("${colName(i)}1", c.heading, STYLE_HEADING)) }
        sb.append("</row>")
        val hyperlinks = StringBuilder()
        rows.forEachIndexed { n, row ->
            val r = n + 2
            sb.append("""<row r="$r">""")
            row.cells.forEachIndexed { i, value ->
                if (value.isEmpty()) return@forEachIndexed
                val ref = "${colName(i)}$r"
                if (i == WorkSheet.PHOTO_LINK_INDEX) {
                    links += value
                    hyperlinks.append("""<hyperlink ref="$ref" r:id="rId${links.size}"/>""")
                    sb.append(textCell(ref, value, STYLE_LINK))
                } else {
                    sb.append(textCell(ref, value, 0))
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        if (hyperlinks.isNotEmpty()) sb.append("<hyperlinks>").append(hyperlinks).append("</hyperlinks>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun textCell(ref: String, text: String, style: Int): String =
        """<c r="$ref" s="$style" t="inlineStr"><is><t xml:space="preserve">${escape(text)}</t></is></c>"""

    private fun sheetRels(links: List<String>): String = buildString {
        append(XML_HEAD)
        append("""<Relationships xmlns="$NS_PKG_REL">""")
        links.forEachIndexed { i, target ->
            append("""<Relationship Id="rId${i + 1}" Type="$NS_REL/hyperlink" Target="${escape(target)}" TargetMode="External"/>""")
        }
        append("</Relationships>")
    }

    /** XML-escapes and drops the characters XML 1.0 cannot hold; every other character is kept exactly. */
    internal fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == '&'.code -> sb.append("&amp;")
                cp == '<'.code -> sb.append("&lt;")
                cp == '>'.code -> sb.append("&gt;")
                cp == '"'.code -> sb.append("&quot;")
                cp == '\r'.code -> sb.append("&#13;")
                cp == '\t'.code || cp == '\n'.code -> sb.appendCodePoint(cp)
                cp < 0x20 || cp == 0xFFFE || cp == 0xFFFF || cp in 0xD800..0xDFFF -> Unit
                else -> sb.appendCodePoint(cp)
            }
        }
        return sb.toString()
    }

    private const val NS_MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val NS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val NS_PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val XML_HEAD = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""

    private const val CONTENT_TYPES = XML_HEAD +
        """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
        """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
        """<Default Extension="xml" ContentType="application/xml"/>""" +
        """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
        """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
        """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
        "</Types>"

    private const val ROOT_RELS = XML_HEAD +
        """<Relationships xmlns="$NS_PKG_REL">""" +
        """<Relationship Id="rId1" Type="$NS_REL/officeDocument" Target="xl/workbook.xml"/>""" +
        "</Relationships>"

    private const val WORKBOOK = XML_HEAD +
        """<workbook xmlns="$NS_MAIN" xmlns:r="$NS_REL"><sheets><sheet name="$SHEET_NAME" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val WORKBOOK_RELS = XML_HEAD +
        """<Relationships xmlns="$NS_PKG_REL">""" +
        """<Relationship Id="rId1" Type="$NS_REL/worksheet" Target="worksheets/sheet1.xml"/>""" +
        """<Relationship Id="rId2" Type="$NS_REL/styles" Target="styles.xml"/>""" +
        "</Relationships>"

    // Fonts: 0 normal, 1 white (heading), 2 blue underlined (link). Fills: 0 none, 1 gray125 (required), 2 dark blue.
    // Borders: 0 none, 1 thin white. Styles: 0 plain, 1 heading (centred, wrapped), 2 link.
    private const val STYLES = XML_HEAD +
        """<styleSheet xmlns="$NS_MAIN">""" +
        """<fonts count="3">""" +
        """<font><sz val="11"/><name val="Calibri"/></font>""" +
        """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""" +
        """<font><u/><sz val="11"/><color rgb="FF0563C1"/><name val="Calibri"/></font>""" +
        "</fonts>" +
        """<fills count="3">""" +
        """<fill><patternFill patternType="none"/></fill>""" +
        """<fill><patternFill patternType="gray125"/></fill>""" +
        """<fill><patternFill patternType="solid"><fgColor rgb="FF$HEADING_FILL_RGB"/><bgColor indexed="64"/></patternFill></fill>""" +
        "</fills>" +
        """<borders count="2">""" +
        """<border><left/><right/><top/><bottom/><diagonal/></border>""" +
        """<border><left style="thin"><color rgb="FFFFFFFF"/></left><right style="thin"><color rgb="FFFFFFFF"/></right>""" +
        """<top style="thin"><color rgb="FFFFFFFF"/></top><bottom style="thin"><color rgb="FFFFFFFF"/></bottom><diagonal/></border>""" +
        "</borders>" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
        """<cellXfs count="3">""" +
        """<xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
        """<xf numFmtId="49" fontId="1" fillId="2" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">""" +
        """<alignment horizontal="center" vertical="center" wrapText="1"/></xf>""" +
        """<xf numFmtId="49" fontId="2" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1"/>""" +
        "</cellXfs>" +
        """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""" +
        "</styleSheet>"
}
