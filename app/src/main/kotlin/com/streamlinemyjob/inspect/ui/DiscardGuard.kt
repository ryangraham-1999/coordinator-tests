package com.streamlinemyjob.inspect.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The "unsaved changes" guard of a form (designs/stage-4-home-and-theme.md 4.8, choice 20). A screen gives `ScreenFrame` a [DiscardGuard];
 * while [changed] is true, Back, the back arrow and the home icon ask "Discard your changes?" before they go.
 */
class DiscardGuard(val changed: () -> Boolean)

/**
 * Remembers what a form held when it opened, so a view model can say whether anything differs now. [current] returns the fields as one value
 * that compares by content (a list or a data class). Photos are not part of it (a photo is saved when taken).
 */
class ChangeTracker(private val current: () -> Any?) {
    private var opened by mutableStateOf<Any?>(NOT_OPENED)

    /** The form now holds what it opened with: after it has loaded what it edits, and after a save that leaves the screen open. */
    fun markOpened() {
        opened = current()
    }

    /** True when the form has opened and any field, chip or dot differs from then. */
    val changed: Boolean get() = opened !== NOT_OPENED && opened != current()

    private companion object {
        val NOT_OPENED = Any()
    }
}
