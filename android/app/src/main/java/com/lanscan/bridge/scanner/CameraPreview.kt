package com.lanscan.bridge.scanner

import android.os.Handler
import android.os.Looper
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors

/**
 * Live back-camera preview plus barcode analysis. Barcode callbacks are marshalled onto the main
 * thread. [isActive] gates the analysis so frames are only decoded while capture is enabled;
 * camera failures (no permission, missing camera) are swallowed so the host screen keeps working
 * for manual entry. Preview and analysis share the same 4:3 aspect ratio so barcode boxes map
 * straight onto the centre-cropped preview used for the multi-code selection markers.
 */
@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    isActive: () -> Boolean,
    onFrame: (FrameScan) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnFrame by rememberUpdatedState(onFrame)
    val currentIsActive by rememberUpdatedState(isActive)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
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
                    .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                val barcodeAnalyzer = BarcodeAnalyzer(isActive = { currentIsActive() }) { frame ->
                    mainHandler.post { currentOnFrame(frame) }
                }
                analyzer = barcodeAnalyzer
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
