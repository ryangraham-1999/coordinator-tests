@file:OptIn(ExperimentalMaterial3Api::class)

package com.streamlinemyjob.inspect.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.navigation.NavHostController
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import com.streamlinemyjob.inspect.ui.theme.appColours
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The navigation controller `ScreenFrame`'s back arrow and home icon use; `CoordinatorNav` provides it. A screen shown without one has no navigation. */
val LocalNav = compositionLocalOf<NavHostController?> { null }

/** One item of a screen's "More" menu (`top-more`): [tag] is the item's test tag; [destructive] items show in the `error` colour. */
class MenuItem(val tag: String, val text: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** A screen's main action (T4): one full-width button, 56 dp tall, 16 dp from the edges, above the navigation bar, outside the scrolling content. */
class BottomAction(val tag: String, val text: String, val enabled: Boolean = true, val onClick: () -> Unit)

/**
 * A screen (designs/stage-4-home-and-theme.md 4.8): a top bar (`top-bar`) with a back arrow (`nav-back`) at the left, then [title], the
 * screen's own [actions], the "More" icon (`top-more`, only when there are [menu] items) and the home icon (`nav-home`), then [content] in a column.
 * [titleContent], when given, is shown in place of the [title] text (the number plate, T6); [title] is still the screen's name.
 * [onBack] and [onHome] go through [guard] first: with unsaved changes they ask "Discard your changes?" (`discard-dialog`). The phone's Back
 * does the same as the back arrow. [scroll], when given, is the scroll state of the screen's scrolling form: while it can scroll further down, the
 * "more below" cue ([ScrollCue], `scroll-more`) floats above the bottom action.
 */
@Composable
fun ScreenFrame(
    title: String,
    titleContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onHome: (() -> Unit)? = null,
    menu: List<MenuItem> = emptyList(),
    bottomAction: BottomAction? = null,
    guard: DiscardGuard? = null,
    scroll: ScrollState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bar = MaterialTheme.appColours
    val nav = LocalNav.current
    val barColours = TopAppBarDefaults.topAppBarColors(
        containerColor = bar.topBar, titleContentColor = bar.onTopBar, navigationIconContentColor = bar.onTopBar, actionIconContentColor = bar.onTopBar,
    )
    val back: () -> Unit = onBack ?: { nav?.popBackStack() }
    val home: () -> Unit = onHome ?: {
        if (nav != null && !nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) { popUpTo(0) }
    }
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guarded = { go: () -> Unit -> if (guard?.changed?.invoke() == true) asking = go else go() }
    // The phone's Back is the back arrow's twin: handled here only while there is something to lose; otherwise the navigation host takes it.
    // Registered only while there is something to lose, so it is the newest handler then and runs before the navigation host's.
    if (guard?.changed?.invoke() == true) BackHandler(enabled = true) { guarded(back) }
    var menuOpen by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(
                title = { if (titleContent != null) titleContent() else Text(title) },
                navigationIcon = {
                    IconButton(onClick = { guarded(back) }, modifier = Modifier.size(MIN_TOUCH_DP.dp).testTag("nav-back")) { Icon(AppIcons.Back, contentDescription = "Back") }
                },
                // Text buttons in the bar take their colour from `primary`, which is the bar's own colour: give them the bar's text colour.
                actions = {
                    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = bar.onTopBar)) { Row(content = actions) }
                    if (menu.isNotEmpty()) {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(MIN_TOUCH_DP.dp).testTag("top-more")) { Icon(AppIcons.More, contentDescription = "More options") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            for (item in menu) {
                                DropdownMenuItem(
                                    text = { Text(item.text, color = if (item.destructive) MaterialTheme.colorScheme.error else LocalContentColor.current) },
                                    onClick = { menuOpen = false; item.onClick() },
                                    modifier = Modifier.testTag(item.tag),
                                )
                            }
                        }
                    }
                    IconButton(onClick = { guarded(home) }, modifier = Modifier.size(MIN_TOUCH_DP.dp).testTag("nav-home")) { Icon(AppIcons.Home, contentDescription = "Home") }
                },
                colors = barColours, modifier = Modifier.testTag("top-bar")) },
        bottomBar = {
            if (bottomAction != null) {
                Button(
                    onClick = bottomAction.onClick,
                    enabled = bottomAction.enabled,
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp).testTag(bottomAction.tag),
                ) { Text(bottomAction.text) }
            }
        },
    ) { padding ->
        Box(Modifier.offMainProbe("frame:$title").fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), content = content)
            if (scroll != null) ScrollCue(scroll, Modifier.align(Alignment.BottomEnd))
        }
    }
    asking?.let { go ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Discard your changes?", modifier = Modifier.testTag("discard-dialog")) },
            confirmButton = { TextButton(onClick = { asking = null; go() }, modifier = Modifier.testTag("confirm")) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { asking = null }, modifier = Modifier.testTag("cancel")) { Text("Keep editing") } },
        )
    }
}

/**
 * A tappable list row (T5): at least 56 dp tall, the row's own content at the left (a column), a chevron at the right. The caller gives the test tag
 * through [modifier]; the divider is the caller's.
 */
@Composable
fun TapRow(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), content = content)
        Icon(AppIcons.ChevronRight, contentDescription = null)
    }
}

/** An icon button (T2): 48 dp touch area, a content description; the caller gives the tag. */
@Composable
fun IconAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    IconButton(onClick = onClick, modifier = modifier.size(MIN_TOUCH_DP.dp), enabled = enabled) { Icon(icon, contentDescription = description) }
}

/** The `error` area of a screen (4.16): the owner's text for the last refused write, if any. */
@Composable
fun ErrorText(message: String?) {
    if (message != null) {
        Text(
            message,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("error").padding(vertical = 8.dp),
        )
    }
}

/** Runs a repository call off the main thread (the repository's calls block). */
suspend fun <T> io(block: () -> T): T =
    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        withContext(Dispatchers.Main.immediate) { withContext(Dispatchers.IO) { block() } }
    } else {
        withContext(Dispatchers.IO) { block() }
    }


/** Investigation only: logs a stack whenever this node is measured, placed, drawn or has its semantics read off the main thread. */
fun Modifier.offMainProbe(where: String): Modifier = this
    .layout { m, c ->
        offMainProbe("$where measure")
        val p = m.measure(c)
        layout(p.width, p.height) { offMainProbe("$where place"); p.place(0, 0) }
    }
    .drawWithContent { offMainProbe("$where draw"); drawContent() }
    .semantics { offMainProbe("$where semantics") }

fun offMainProbe(what: String) {
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
        val t = Thread.currentThread()
        android.util.Log.e("OFFMAIN", "$what on thread ${t.name} id=${t.id}", Throwable())
    }
}
