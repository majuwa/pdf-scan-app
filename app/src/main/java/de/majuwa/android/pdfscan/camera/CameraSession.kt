package de.majuwa.android.pdfscan.camera

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Display
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfoUnavailableException
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.InitializationException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.takePicture
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import androidx.lifecycle.repeatOnLifecycle
import de.majuwa.android.pdfscan.imaging.CaptureHint
import de.majuwa.android.pdfscan.imaging.FrameState
import de.majuwa.android.pdfscan.imaging.HintFilter
import de.majuwa.android.pdfscan.imaging.isTilted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds

private val OPEN_TIMEOUT = 10.seconds
private const val JPEG_QUALITY = 95

/** Enough to judge glare and sharpness. */
private val ANALYSIS_SIZE = Size(1280, 960)

/** The camera while the camera screen is shown, on the back if possible. All functions belong to the main thread. */
class CameraSession(
    context: Context,
) {
    private val context = context.applicationContext
    private val mutableSurfaceRequest = MutableStateFlow<SurfaceRequest?>(null)
    private val mutableHint = MutableStateFlow<CaptureHint?>(null)
    private val mutableProblem = MutableStateFlow(false)
    private var capture: ImageCapture? = null

    /** What the preview draws into; null until the camera is bound. */
    val surfaceRequest: StateFlow<SurfaceRequest?> = mutableSurfaceRequest.asStateFlow()
    val hint: StateFlow<CaptureHint?> = mutableHint.asStateFlow()

    /** Whether the bound camera reports an error, such as that another app uses it. */
    val problem: StateFlow<Boolean> = mutableProblem.asStateFlow()

    /**
     * Runs the camera for [owner] until cancelled. [display] is the one that shows the preview.
     * Throws [CameraUnavailableException] when there is no camera that can be bound.
     */
    suspend fun run(
        owner: LifecycleOwner,
        display: Display?,
    ) {
        // Whatever dispatcher calls: binding, observers and their removal need the main thread.
        withContext(Dispatchers.Main.immediate) { runOnMain(owner, display) }
    }

    private suspend fun runOnMain(
        owner: LifecycleOwner,
        display: Display?,
    ) {
        val provider = provider()
        val useCases = useCases(display)
        val frames = Channel<FrameState>(Channel.CONFLATED)
        val executor = Executors.newSingleThreadExecutor()
        var observer: Observer<CameraState>? = null
        var camera: Camera? = null
        val turns = turnListener(display, useCases.preview)
        try {
            useCases.analysis.setAnalyzer(executor, FrameReader { frames.trySend(it) })
            val (bound, analysing) = bind(provider, owner, useCases)
            camera = bound
            capture = useCases.capture
            observer = Observer { state -> mutableProblem.value = state.error != null }
            bound.cameraInfo.cameraState.observe(owner, observer)
            displays()?.registerDisplayListener(turns, Handler(Looper.getMainLooper()))
            coroutineScope {
                hints(owner, frames.takeIf { analysing })
                awaitCancellation()
            }
        } finally {
            capture = null
            displays()?.unregisterDisplayListener(turns)
            observer?.let { camera?.cameraInfo?.cameraState?.removeObserver(it) }
            useCases.analysis.clearAnalyzer()
            // Only the own use cases: another activity can have its own.
            provider.unbind(useCases.preview, useCases.capture, useCases.analysis)
            executor.shutdown()
            mutableSurfaceRequest.value = null
            mutableHint.value = null
            mutableProblem.value = false
        }
    }

    /** Writes a photo to [file]. [rotation] is that of the display when the shutter was pressed. */
    suspend fun shoot(
        file: File,
        rotation: Int,
    ) {
        val bound = capture ?: throw PhotoFailedException()
        bound.targetRotation = rotation
        try {
            bound.takePicture(ImageCapture.OutputFileOptions.Builder(file).build())
        } catch (e: ImageCaptureException) {
            throw PhotoFailedException(e)
        }
    }

    private class UseCases(
        val preview: Preview,
        val capture: ImageCapture,
        val analysis: ImageAnalysis,
    )

    private suspend fun provider(): ProcessCameraProvider =
        try {
            withTimeoutOrNull(OPEN_TIMEOUT) { ProcessCameraProvider.awaitInstance(context) }
                ?: throw CameraUnavailableException()
        } catch (e: InitializationException) {
            throw CameraUnavailableException(e)
        }

    private fun useCases(display: Display?): UseCases {
        val rotation = display?.rotation
        val preview =
            Preview
                .Builder()
                .setResolutionSelector(fourByThree(null))
                .apply { rotation?.let(::setTargetRotation) }
                .build()
        preview.setSurfaceProvider { mutableSurfaceRequest.value = it }
        val capture =
            ImageCapture
                .Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                .setJpegQuality(JPEG_QUALITY)
                .setResolutionSelector(fourByThree(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY))
                .build()
        val analysisSize =
            ResolutionStrategy(ANALYSIS_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        val analysis =
            ImageAnalysis
                .Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(fourByThree(analysisSize))
                .build()
        return UseCases(preview, capture, analysis)
    }

    private fun fourByThree(resolution: ResolutionStrategy?): ResolutionSelector =
        ResolutionSelector
            .Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .apply { resolution?.let(::setResolutionStrategy) }
            .build()

    /** Some large devices have a camera on the front only. */
    private fun selector(provider: ProcessCameraProvider): CameraSelector =
        try {
            listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                .firstOrNull(provider::hasCamera)
                ?: throw CameraUnavailableException()
        } catch (e: CameraInfoUnavailableException) {
            throw CameraUnavailableException(e)
        }

    /** The bound camera, and whether it also delivers frames to check. */
    private fun bind(
        provider: ProcessCameraProvider,
        owner: LifecycleOwner,
        useCases: UseCases,
    ): Pair<Camera, Boolean> {
        val camera = selector(provider)
        return try {
            provider.bindToLifecycle(owner, camera, useCases.preview, useCases.capture, useCases.analysis) to true
        } catch (ignored: IllegalArgumentException) {
            bindWithoutAnalysis(provider, owner, useCases)
        } catch (ignored: IllegalStateException) {
            bindWithoutAnalysis(provider, owner, useCases)
        }
    }

    private fun bindWithoutAnalysis(
        provider: ProcessCameraProvider,
        owner: LifecycleOwner,
        useCases: UseCases,
    ): Pair<Camera, Boolean> =
        try {
            provider.bindToLifecycle(owner, selector(provider), useCases.preview, useCases.capture) to false
        } catch (e: IllegalArgumentException) {
            throw CameraUnavailableException(e)
        } catch (e: IllegalStateException) {
            throw CameraUnavailableException(e)
        }

    private fun CoroutineScope.hints(
        owner: LifecycleOwner,
        frames: Channel<FrameState>?,
    ) {
        var tilt: Double? = null
        launch {
            // The camera stops with the activity by itself, the sensor has to be told.
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TiltSensor(context).degrees().collect { tilt = it }
            }
        }
        launch {
            val filter = HintFilter()
            if (frames != null) {
                for (state in frames) mutableHint.value = filter.update(state.blurred, state.glare, isTilted(tilt))
            } else {
                while (true) {
                    delay(CHECK_INTERVAL)
                    mutableHint.value = filter.update(blurred = false, glare = false, tilted = isTilted(tilt))
                }
            }
        }
    }

    private fun displays(): DisplayManager? = context.getSystemService(DisplayManager::class.java)

    /** Turning the phone upside down does not recreate the activity, so the preview is told here. */
    private fun turnListener(
        display: Display?,
        preview: Preview,
    ) = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (display != null && displayId == display.displayId) preview.targetRotation = display.rotation
        }
    }
}
