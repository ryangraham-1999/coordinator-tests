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
    /** One file. */
    fun share(file: File, mime: String, onChosen: () -> Unit): Boolean = shareAll(listOf(file), mime, onChosen)

    /** Several files at once (the car's photos, stage 7 design 4.8). */
    fun shareAll(files: List<File>, mime: String, onChosen: () -> Unit): Boolean

    /**
     * Opens [file] straight in the app [packageName] ("Open in Excel", 17 Dec), or in any app that opens [mime] when that one is not on the
     * phone. Returns false when no app can open it.
     */
    fun openIn(packageName: String, file: File, mime: String): Boolean

    /** Stops listening for a pick (the screen is gone). */
    fun close() {}
}

/** The real [FileSharer]: `ACTION_SEND` (or `ACTION_SEND_MULTIPLE`) on `FileProvider` Uris in a chooser whose result goes to a receiver registered while the screen is open. */
class AndroidFileSharer(private val context: Context) : FileSharer {
    private var receiver: BroadcastReceiver? = null

    override fun shareAll(files: List<File>, mime: String, onChosen: () -> Unit): Boolean {
        close()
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
            context.startActivity(chooserIntent(context, files, mime, pending.intentSender))
            true
        } catch (e: ActivityNotFoundException) {
            close()
            false
        }
    }

    override fun openIn(packageName: String, file: File, mime: String): Boolean {
        val view = viewIntent(context, file, mime)
        for (intent in listOf(Intent(view).setPackage(packageName), view)) {
            try {
                context.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                // not on the phone: try the next
            }
        }
        return false
    }

    override fun close() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    companion object {
        fun authority(context: Context): String = context.packageName + ".files"

        /**
         * The share sheet intent for [files]. Each file goes in as a `FileProvider` Uri, both in `EXTRA_STREAM` and in the intent's `ClipData`,
         * with read permission, so the picked app (OneDrive) can read every one of them.
         *
         * The sheet opens in the app's own screen stack when [context] is (or wraps) a screen. It opens in a new stack only when there is no
         * screen to open it from. Opening it in a new stack from a screen made OneDrive show a black screen (17 Dec): OneDrive's upload
         * screen landed on an empty stack of its own instead of on top of the app.
         */
        fun chooserIntent(context: Context, files: List<File>, mime: String, sender: android.content.IntentSender?): Intent {
            val uris = ArrayList(files.map { FileProvider.getUriForFile(context, authority(context), it) })
            val send = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris))
                .setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.isNotEmpty()) {
                val clip = android.content.ClipData.newUri(context.contentResolver, files[0].name, uris[0])
                uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
                send.clipData = clip
            }
            val chooser = Intent.createChooser(send, null, sender)
            if (findActivity(context) == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return chooser
        }

        /** Microsoft Excel's package name: "Open in Excel" goes straight to it when it is on the phone. */
        const val EXCEL = "com.microsoft.office.excel"

        /**
         * The "open this file" intent (`ACTION_VIEW`) for [file]: Excel takes a spreadsheet this way, not through the share menu (17 Dec: Excel
         * was not in ryan's share menu). Read permission only; a new screen stack only when there is no screen behind [context].
         */
        fun viewIntent(context: Context, file: File, mime: String): Intent {
            val uri = FileProvider.getUriForFile(context, authority(context), file)
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (findActivity(context) == null) view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return view
        }

        /** The screen behind [context], unwrapping theme wrappers; null for the app context. */
        fun findActivity(context: Context): android.app.Activity? {
            var c: Context? = context
            while (c != null) {
                if (c is android.app.Activity) return c
                c = (c as? android.content.ContextWrapper)?.baseContext
            }
            return null
        }
    }
}
