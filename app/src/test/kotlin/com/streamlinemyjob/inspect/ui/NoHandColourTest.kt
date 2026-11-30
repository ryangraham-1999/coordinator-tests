package com.streamlinemyjob.inspect.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Nothing is coloured by hand" (designs/stage-4-home-and-theme.md 6, section 9): no `Color(0x`, `Color(red`, `Color.<Name>` or `Color(` literal in
 * `app/src/main/kotlin` outside `ui/theme/`, except lines marked `// colour-ok: <reason>`.
 */
class NoHandColourTest {
    private val literal = Regex("""\bColor\s*\(|\bColor\.[A-Za-z]""")
    private val root = File(System.getProperty("smj.mainKotlinDir") ?: "src/main/kotlin")

    /** The offending `file:line: text` entries in [files] (each given with its path relative to the source root). */
    fun offences(files: List<Pair<String, String>>): List<String> = files.flatMap { (path, text) ->
        if ("/ui/theme/" in "/$path") return@flatMap emptyList<String>()
        text.lines().mapIndexedNotNull { i, line ->
            val code = line.substringBefore("//")
            if (literal.containsMatchIn(code) && !line.contains("// colour-ok:")) "$path:${i + 1}: ${line.trim()}" else null
        }
    }

    private fun sources(): List<Pair<String, String>> = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { it.relativeTo(root).path to it.readText() }.toList()

    @Test fun noScreenIsColouredByHand() {
        assertTrue("source dir ${root.absolutePath} must hold the app's code", sources().size > 20)
        assertEquals(emptyList<String>(), offences(sources()))
    }

    @Test fun aPlantedColourRedFailsWithFileAndLine() {
        val planted = offences(listOf("ui/SomeScreen.kt" to "fun a() {\n    val c = Color.Red\n}\n"))
        assertEquals(listOf("ui/SomeScreen.kt:2: val c = Color.Red"), planted)
        assertEquals(1, offences(listOf("ui/X.kt" to "val c = Color(0xFF112233)")).size)
        assertEquals(1, offences(listOf("ui/X.kt" to "val c = Color(red = 1f, green = 0f, blue = 0f)")).size)
    }

    @Test fun theThemeFolderAndMarkedLinesAreAllowed() {
        assertEquals(emptyList<String>(), offences(listOf("ui/theme/AppTheme.kt" to "val c = Color(0xFF112233)")))
        assertEquals(emptyList<String>(), offences(listOf("ui/DrawingStatus.kt" to "val c = Color.Black // colour-ok: a mask tinted by the theme")))
    }
}
