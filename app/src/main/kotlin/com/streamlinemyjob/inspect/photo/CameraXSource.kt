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
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.streamlinemyjob.inspect.core.Photos
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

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

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var bound: List<UseCase> = emptyList()
    private var released = false

    /**
     * Binds once [owner] is resumed (the screen is really in front, not still behind the permission dialog or the folder picker), then starts
     * CameraX. If CameraX comes up seeing no back camera, or the bind is refused, it is shut down and started again, up to [ATTEMPTS] times
     * [RETRY_MS] apart, before [onError] is told; a CameraX that started while the phone listed no cameras otherwise stays that way until the
     * app is killed (ryan's phone, 12 Dec 2026: "No available camera can be found. Cams:0" on the fast mode Photo step).
     */
    override fun bind(owner: LifecycleOwner, previewView: PreviewView, onError: (String) -> Unit) {
        preview = previewView
        released = false
        whenResumed(owner) { start(owner, previewView, onError, 1) }
    }

    private fun whenResumed(owner: LifecycleOwner, go: () -> Unit) {
        val lifecycle = owner.lifecycle
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            go()
            return
        }
        lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_RESUME) {
                    lifecycle.removeObserver(this)
                    if (!released) go()
                } else if (event == Lifecycle.Event.ON_DESTROY) {
                    lifecycle.removeObserver(this)
                }
            }
        })
    }

    private fun start(owner: LifecycleOwner, previewView: PreviewView, onError: (String) -> Unit, attempt: Int) {
        if (released) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                if (released) return@addListener
                if (owner.lifecycle.currentState == Lifecycle.State.DESTROYED) return@addListener
                var p: ProcessCameraProvider? = null
                try {
                    p = future.get()
                    provider = p
                    check(hasBackCamera(p)) { "No back camera found (CameraX sees ${p.availableCameraInfos.size} cameras)" }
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
                    bound = listOf(previewUse, cap)
                    capture = cap
                    reopens = 0
                    watchOpen(p, owner)
                } catch (t: Throwable) {
                    if (attempt < ATTEMPTS && !released) {
                        // Start CameraX again from scratch: its list of cameras is only read when it starts.
                        val restart = { main.postDelayed({ start(owner, previewView, onError, attempt + 1) }, RETRY_MS) }
                        if (p != null) {
                            provider = null
                            @Suppress("VisibleForTests")
                            val shut = p.shutdownAsync()
                            shut.addListener({ restart() }, ContextCompat.getMainExecutor(context))
                        } else {
                            restart()
                        }
                    } else {
                        onError(t.message ?: t.javaClass.simpleName)
                    }
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    private var reopens = 0
    private var watched: androidx.camera.core.CameraInfo? = null

    /**
     * Android refuses to open the camera for an app that is not in front ("Permission Denial: can't use the camera"). If the camera was
     * asked for just as the app came back from the permission dialog, CameraX gives up after 10 s and waits (PENDING_OPEN) for good: a black
     * preview and a shutter that never answers (ryan's phone, 12 Dec 2026; reproduced on the test phone). So whenever the camera ends up
     * waiting or in error while the screen is in front, this source's use cases are unbound and bound again, which asks Android afresh,
     * up to [REOPENS] times in a row.
     */
    private fun watchOpen(p: ProcessCameraProvider, owner: LifecycleOwner) {
        val info = camera?.cameraInfo ?: return
        if (watched === info) return
        watched = info
        info.cameraState.observe(owner) { state ->
            if (released) return@observe
            when {
                state.type == androidx.camera.core.CameraState.Type.OPEN -> reopens = 0
                state.type == androidx.camera.core.CameraState.Type.PENDING_OPEN || state.error != null -> {
                    if (reopens >= REOPENS) return@observe
                    reopens++
                    main.postDelayed({ rebind(p, owner) }, RETRY_MS)
                }
            }
        }
    }

    private fun rebind(p: ProcessCameraProvider, owner: LifecycleOwner) {
        if (released || bound.isEmpty()) return
        if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        try {
            val own = bound.toTypedArray()
            p.unbind(*own)
            camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, *own)
            watchOpen(p, owner)
        } catch (e: Exception) {
            // Left as it is; the next state change or a shutter press says what is wrong.
        }
    }

    private fun hasBackCamera(p: ProcessCameraProvider): Boolean = try {
        p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
    } catch (e: Exception) {
        false
    }

    override suspend fun takeShot(): Shot {
        val cap = capture ?: throw CaptureFailed("The camera is not ready")
        // A shot the camera never answers would leave the shutter greyed for good (ryan's phone, 12 Dec 2026); after
        // [SHOT_TIMEOUT_MS] it fails with a message instead, and the shutter can be pressed again.
        return withTimeoutOrNull(SHOT_TIMEOUT_MS) { shot(cap) } ?: throw CaptureFailed("The camera did not answer. Press Take photo again")
    }

    private suspend fun shot(cap: ImageCapture): Shot {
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

    /** Unbinds only this source's own preview and shutter, so a screen that is going away never stops the camera of the screen replacing it. */
    override fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
        val own = bound.toTypedArray()
        if (own.isNotEmpty()) provider?.unbind(*own)
        bound = emptyList()
        camera = null
        capture = null
    }

    companion object {
        /** How many times CameraX is started before the error is shown, and the wait between starts. */
        const val ATTEMPTS = 4
        const val RETRY_MS = 500L

        /** How many times in a row a waiting camera is unbound and bound again. */
        const val REOPENS = 5

        /** How long a shot may take before it fails. */
        const val SHOT_TIMEOUT_MS = 10_000L
    }
}
