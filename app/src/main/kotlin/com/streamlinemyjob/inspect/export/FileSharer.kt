package com.streamlinemyjob.inspect.export

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands a file to the Android share sheet (stage 7 design 4.1, 4.6, 4.7). [onChosen] runs once when the owner picks an app in the sheet; backing out
 * of the sheet never calls it. Returns false when the sheet could not open. The app never sends anything itself.
 */
interface FileSharer {
    fun share(file: File, mime: String, onChosen: () -> Unit): Boolean

    /** Stops listening for a pick (the screen is gone). */
    fun close() {}
}

/** The real [FileSharer]: `ACTION_SEND` on a `FileProvider` Uri in a chooser whose result goes to a receiver registered while the screen is open. */
class AndroidFileSharer(private val context: Context) : FileSharer {
    private var receiver: BroadcastReceiver? = null

    override fun share(file: File, mime: String, onChosen: () -> Unit): Boolean {
        close()
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val action = context.packageName + ".SHARE_CHOSEN"
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                close()
                onChosen()
            }
        }
        receiver = r
        ContextCompat.registerReceiver(context, r, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        // The system fills in which app was picked, so the PendingIntent must be mutable on Android 12 and later.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), flags)
        return try {
            context.startActivity(Intent.createChooser(send, null, pending.intentSender).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            close()
            false
        }
    }

    override fun close() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    companion object {
        fun authority(context: Context): String = context.packageName + ".files"
    }
}
