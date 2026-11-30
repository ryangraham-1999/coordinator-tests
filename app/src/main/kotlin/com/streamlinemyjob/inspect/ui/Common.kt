@file:OptIn(ExperimentalMaterial3Api::class)

package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.ColumnScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A screen: a top bar with [title] and [actions], then [content] in a column. */
@Composable
fun ScreenFrame(
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bar = MaterialTheme.appColours
    val barColours = TopAppBarDefaults.topAppBarColors(
        containerColor = bar.topBar, titleContentColor = bar.onTopBar, navigationIconContentColor = bar.onTopBar, actionIconContentColor = bar.onTopBar,
    )
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(
                title = { Text(title) },
                // Text buttons in the bar take their colour from `primary`, which is the bar's own colour: give them the bar's text colour (S4.7 redoes the icons).
                actions = { MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = bar.onTopBar)) { Row(content = actions) } },
                colors = barColours, modifier = Modifier.testTag("top-bar")) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), content = content)
    }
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
suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
