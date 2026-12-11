package com.streamlinemyjob.inspect.photo

import android.content.Context
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.streamlinemyjob.inspect.core.Photos
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * The phone's back camera through CameraX (designs/stage-2-camera.md 4.7): `Preview` and `ImageCapture`, 4:3, asked for
 * [Photos.CAPTURE_WIDTH] x [Photos.CAPTURE_HEIGHT], minimum latency. A shot is taken into memory ([ImageCapture.OnImageCapturedCallback]),
 * never to a file through CameraX.
 */
class CameraXSource(private val context: Context) : CameraSource {
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var preview: PreviewView? = null
    private var flashMode = ImageCapture.FLASH_MODE_OFF

    override fun bind(owner: LifecycleOwner, previewView: PreviewView, onError: (String) -> Unit) {
        preview = previewView
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    val p = future.get()
                    provider = p
                    val previewUse = Preview.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build(),
                        )
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }
                    val cap = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setFlashMode(flashMode)
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(Photos.CAPTURE_WIDTH, Photos.CAPTURE_HEIGHT),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                    ),
                                )
                                .build(),
                        )
                        .build()
                    p.unbindAll()
                    camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, previewUse, cap)
                    capture = cap
                } catch (t: Throwable) {
                    onError(t.message ?: t.javaClass.simpleName)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    override suspend fun takeShot(): Shot {
        val cap = capture ?: throw CaptureFailed("The camera is not ready")
        return suspendCancellableCoroutine { cont ->
            cap.takePicture(
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        try {
                            val jpeg = if (image.format == android.graphics.ImageFormat.JPEG && image.planes.size == 1) {
                                image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.duplicate().get(it) } }
                            } else null
                            val shot = Shot(image.toBitmap(), image.imageInfo.rotationDegrees, jpeg)
                            if (cont.isActive) cont.resume(shot) else shot.bitmap.recycle()
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(CaptureFailed(t.message ?: "toBitmap failed", t))
                        } finally {
                            image.close()
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resumeWithException(CaptureFailed("capture error ${exception.imageCaptureError}", exception))
                    }
                },
            )
        }
    }

    override fun setFlash(mode: Int) {
        flashMode = mode
        capture?.flashMode = mode
    }

    override fun zoom(factor: Float) {
        val c = camera ?: return
        val now = c.cameraInfo.zoomState.value?.zoomRatio ?: return
        c.cameraControl.setZoomRatio(now * factor)
    }

    override fun focus(x: Float, y: Float) {
        val c = camera ?: return
        val view = preview ?: return
        val point = view.meteringPointFactory.createPoint(x, y)
        c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    override fun release() {
        provider?.unbindAll()
        camera = null
        capture = null
    }
}
