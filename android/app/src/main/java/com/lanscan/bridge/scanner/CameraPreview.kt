package com.lanscan.bridge.scanner

import android.os.Handler
import android.os.Looper
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Analysis target resolution: 4:3 and about 1.2 MP. CameraX would otherwise analyse VGA frames,
 * where ML Kit frequently decodes only one of several visible codes per frame; a sharper frame
 * lets it report every code at once (and decode more reliably) so the multi-code freeze opens on
 * the first attempt. The fallback rule never drops below the bound while a larger 4:3 size exists.
 */
private val ANALYSIS_TARGET_SIZE = Size(1280, 960)

/**
 * Live back-camera preview plus barcode analysis. Barcode callbacks are marshalled onto the main
 * thread. [isActive] gates the analysis so frames are only decoded while capture is enabled;
 * camera failures (no permission, missing camera) are swallowed so the host screen keeps working
 * for manual entry. Preview and analysis share the same 4:3 aspect ratio so barcode boxes map
 * straight onto the centre-cropped preview / frozen still used for the multi-code selection
 * markers; analysis runs at [ANALYSIS_TARGET_SIZE] rather than VGA so several codes are decoded
 * in one frame.
 *
 * When several codes are detected the analyzer freezes the best frame and reports it through
 * [onFrozen]; while [isChoosing] is true the frozen still is on screen and live decoding pauses.
 * Returning [isChoosing] to false (selection completed or dismissed) releases the still so live
 * scanning resumes. [heldCode] is the code the scan debounce currently keeps suppressed; frames
 * containing it must not open the multi-code still again.
 */
@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    isActive: () -> Boolean,
    isChoosing: Boolean,
    heldCode: () -> String?,
    onFrame: (FrameScan) -> Unit,
    onFrozen: (FrozenMultiFrame) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnFrame by rememberUpdatedState(onFrame)
    val currentOnFrozen by rememberUpdatedState(onFrozen)
    val currentIsActive by rememberUpdatedState(isActive)
    val currentHeldCode by rememberUpdatedState(heldCode)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val analyzerRef = remember { AtomicReference<BarcodeAnalyzer?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(isChoosing) {
        if (!isChoosing) analyzerRef.get()?.releaseFrozen()
    }

    DisposableEffect(lifecycleOwner) {
        var released = false
        var provider: ProcessCameraProvider? = null
        var analyzer: BarcodeAnalyzer? = null
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)

        future.addListener({
            if (released) return@addListener
            try {
                val cameraProvider = future.get()
                provider = cameraProvider
                val preview = Preview.Builder()
                    .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    .build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    ANALYSIS_TARGET_SIZE,
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                )
                            )
                            .build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                val barcodeAnalyzer = BarcodeAnalyzer(
                    executor = executor,
                    isActive = { currentIsActive() },
                    heldCode = { currentHeldCode() },
                    onFrame = { frame -> mainHandler.post { currentOnFrame(frame) } },
                    onFrozen = { frame -> mainHandler.post { currentOnFrozen(frame) } },
                )
                analyzer = barcodeAnalyzer
                analyzerRef.set(barcodeAnalyzer)
                analysis.setAnalyzer(executor, barcodeAnalyzer)
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
            } catch (_: Exception) {
                // Camera unavailable or permission revoked; scanning UI falls back to manual input.
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            released = true
            analyzerRef.set(null)
            runCatching { analyzer?.close() }
            runCatching { provider?.unbindAll() }
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}
