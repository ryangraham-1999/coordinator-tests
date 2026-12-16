package com.streamlinemyjob.inspect.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.AlloyFinish

/**
 * "Alloys: Diamond cut / Silver" (stage 7 design 4.8a): two buttons, neither picked to start. Tapping the picked one again clears it.
 * Used on the car screen and at the top of fast mode's Wheels tab. Tags `alloy-finish:DC` and `alloy-finish:SIL`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlloyFinishRow(selected: AlloyFinish?, onPick: (AlloyFinish?) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Alloys:", style = MaterialTheme.typography.titleMedium)
        for ((finish, label) in listOf(AlloyFinish.DC to "Diamond cut", AlloyFinish.SIL to "Silver")) {
            FilterChip(
                selected = selected == finish,
                onClick = { onPick(if (selected == finish) null else finish) },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("alloy-finish:${finish.name}"),
            )
        }
    }
}

/** What "Paste link" reads: the debug hook's text when set, else the first item on the phone's clipboard. Null when there is nothing. */
fun clipboardText(container: AppContainer, context: Context): String? {
    container.clipboardOverride?.let { return it }
    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip ?: return null
    return if (clip.itemCount == 0) null else clip.getItemAt(0).coerceToText(context)?.toString()
}
