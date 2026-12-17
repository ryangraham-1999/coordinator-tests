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
     * Sends [files] straight to the app [packageName] (OneDrive for the car's photos), with no share sheet in between. Returns false when that
     * app is not on the phone, so the caller can fall back to [shareAll].
     */
    fun sendTo(packageName: String, files: List<File>, mime: String): Boolean = false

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

    override fun sendTo(packageName: String, files: List<File>, mime: String): Boolean {
        val send = sendIntent(context, files, mime).setPackage(packageName)
        if (findActivity(context) == null) send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(send)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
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
            val chooser = Intent.createChooser(sendIntent(context, files, mime), null, sender)
            if (findActivity(context) == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return chooser
        }

        /** OneDrive's package name: "Share photos to OneDrive" goes straight to it when it is on the phone. */
        const val ONEDRIVE = "com.microsoft.skydrive"

        /** The `ACTION_SEND` / `ACTION_SEND_MULTIPLE` intent for [files]: `FileProvider` Uris in `EXTRA_STREAM` and `ClipData`, with read permission. */
        fun sendIntent(context: Context, files: List<File>, mime: String): Intent {
            val uris = ArrayList(files.map { FileProvider.getUriForFile(context, authority(context), it) })
            val send = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris))
                .setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.isNotEmpty()) {
                val clip = android.content.ClipData.newUri(context.contentResolver, files[0].name, uris[0])
                uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
                send.clipData = clip
            }
            return send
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
