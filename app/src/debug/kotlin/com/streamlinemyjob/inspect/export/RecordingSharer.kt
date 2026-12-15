package com.streamlinemyjob.inspect.export

import java.io.File

/**
 * The debug build's [FileSharer] (stage 7 design 6): records each file instead of opening the share sheet, and runs [onChosen] at once when [picks]
 * is true (an app was picked) or never when false (the owner backed out).
 */
class RecordingSharer(private val picks: Boolean) : FileSharer {
    private val seen = java.util.Collections.synchronizedList(ArrayList<File>())

    val files: List<File> get() = synchronized(seen) { seen.toList() }

    override fun share(file: File, mime: String, onChosen: () -> Unit): Boolean {
        seen += file
        if (picks) onChosen()
        return true
    }
}
