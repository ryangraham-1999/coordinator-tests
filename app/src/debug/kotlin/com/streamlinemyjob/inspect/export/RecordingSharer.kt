package com.streamlinemyjob.inspect.export

import java.io.File

/**
 * The debug build's [FileSharer] (stage 7 design 6): records each file instead of opening the share sheet, and runs [onChosen] at once when [picks]
 * is true (an app was picked) or never when false (the owner backed out).
 */
class RecordingSharer(private val picks: Boolean) : FileSharer {
    private val seen = java.util.Collections.synchronizedList(ArrayList<File>())

    val files: List<File> get() = synchronized(seen) { seen.toList() }

    /** One entry per call: the files of each share, oldest first. */
    val calls: List<List<File>> get() = synchronized(seen2) { seen2.toList() }
    private val seen2 = java.util.Collections.synchronizedList(ArrayList<List<File>>())

    override fun shareAll(files: List<File>, mime: String, onChosen: () -> Unit): Boolean {
        seen += files
        seen2 += listOf(files)
        if (picks) onChosen()
        return true
    }
}
