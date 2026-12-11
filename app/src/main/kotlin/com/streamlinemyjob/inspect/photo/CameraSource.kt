package com.streamlinemyjob.inspect.photo

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner

/** What the camera hands back when the shutter is pressed (designs/stage-2-camera.md 2): [rotationDegrees] is how far it must be turned clockwise to be upright. [jpeg] is the shot's own JPEG bytes when the camera has them (stage 6 4.5: a pending photo keeps them as they are). */
class Shot(val bitmap: Bitmap, val rotationDegrees: Int, val jpeg: ByteArray? = null)

/** The camera did not hand back a shot (`CAMERA_CAPTURE`); the message says why. */
class CaptureFailed(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * What the camera screen takes shots from (4.9): CameraX on the phone, the debug build's fake source in tests. Calls come on the
 * main thread except [takeShot], which is a suspend call.
 */
interface CameraSource {
    /** Starts the preview in [previewView] and readies the shutter, for as long as [owner] lives. [onError] says why it could not. */
    fun bind(owner: LifecycleOwner, previewView: PreviewView, onError: (String) -> Unit)

    /** Takes one picture into memory (never to a file) or throws [CaptureFailed]. */
    suspend fun takeShot(): Shot

    /** [mode] is one of `ImageCapture.FLASH_MODE_OFF`, `_AUTO`, `_ON`. */
    fun setFlash(mode: Int)

    /** Multiplies the zoom by [factor] (a pinch). */
    fun zoom(factor: Float)

    /** Focuses on the point ([x], [y]) of the preview, in the preview's pixels. */
    fun focus(x: Float, y: Float)

    /** Lets go of the camera. */
    fun release()
}
