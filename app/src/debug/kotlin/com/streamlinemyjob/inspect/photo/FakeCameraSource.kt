package com.streamlinemyjob.inspect.photo

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner

/** One picture the fake camera hands back: ARGB [pixels] of [width] x [height], to be turned [rotationDegrees] clockwise to be upright. */
class FakeShot(val width: Int, val height: Int, val pixels: IntArray, val rotationDegrees: Int = 0)

/**
 * The test camera (designs/stage-2-camera.md 4.9): hands back the given images as shots, in turn, again from the first after the last. It
 * shows no picture in the preview, so the tests never depend on what an emulator's virtual scene shows. Debug build only.
 */
class FakeCameraSource(private val shots: List<FakeShot>) : CameraSource {
    private var next = 0

    override fun bind(owner: LifecycleOwner, previewView: PreviewView, onError: (String) -> Unit) = Unit

    override suspend fun takeShot(): Shot {
        val s = shots[next % shots.size]
        next++
        return Shot(Bitmap.createBitmap(s.pixels, s.width, s.height, Bitmap.Config.ARGB_8888), s.rotationDegrees)
    }

    override fun setFlash(mode: Int) = Unit

    override fun zoom(factor: Float) = Unit

    override fun focus(x: Float, y: Float) = Unit

    override fun release() = Unit
}
