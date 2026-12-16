package com.streamlinemyjob.inspect.export

import com.streamlinemyjob.inspect.core.SheetRow
import com.streamlinemyjob.inspect.core.WorkSheetText
import java.io.File
import java.time.LocalDateTime

/** The export file on disk (stage 7 design 4.4): `cache/exports/Work sheet <dd>-<Mon> <HH-MM>.xlsx`, files older than 7 days deleted when the screen opens. */
object WorkSheetFile {
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun dir(cacheDir: File): File = File(cacheDir, "exports")

    /** Writes [rows] to a new file in [dir] named for [now]; a second file in the same minute replaces the first. */
    fun write(dir: File, rows: List<SheetRow>, now: LocalDateTime): File {
        dir.mkdirs()
        val file = File(dir, WorkSheetText.fileName(now))
        file.outputStream().use { XlsxWriter.write(rows, it) }
        return file
    }

    /** Deletes the .xlsx files in [dir] last changed more than [MAX_AGE_MS] before [nowMs]; returns how many went. */
    fun cleanOld(dir: File, nowMs: Long): Int =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".xlsx") && nowMs - f.lastModified() > MAX_AGE_MS }.orEmpty().count { it.delete() }
}
