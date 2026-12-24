package com.example.ui.components

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.MoroccanNavy
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors

/**
 * Pure QR decoding helper using ZXing [QRCodeReader] over planar YUV luminance buffers.
 * Separated from UI/ViewModel verification logic so camera frame decoding remains testable
 * and independent of backend business rules.
 */
object QrFrameDecoder {
    private val decodeHints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true
    )

    fun decodeFromLuminance(
        yBytes: ByteArray,
        width: Int,
        height: Int
    ): String? {
        if (width <= 0 || height <= 0 || yBytes.size < width * height) return null
        val reader = QRCodeReader()
        val source = PlanarYUVLuminanceSource(
            yBytes,
            width,
            height,
            0,
            0,
            width,
            height,
            false
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return try {
            reader.decode(bitmap, decodeHints)?.text?.takeIf { it.isNotBlank() }
        } catch (_: NotFoundException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            reader.reset()
        }
    }

    fun extractYPlaneBytes(image: ImageProxy): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val out = ByteArray(width * height)

        buffer.rewind()
        if (pixelStride == 1 && rowStride == width) {
            buffer.get(out, 0, out.size)
            return out
        }

        val rowBytes = ByteArray(rowStride)
        for (row in 0 until height) {
            val remaining = buffer.remaining()
            if (remaining <= 0) break
            val readLen = minOf(rowStride, remaining)
            buffer.get(rowBytes, 0, readLen)
            if (pixelStride == 1) {
                System.arraycopy(rowBytes, 0, out, row * width, minOf(width, readLen))
            } else {
                var col = 0
                var srcIdx = 0
                while (col < width && srcIdx < readLen) {
                    out[row * width + col] = rowBytes[srcIdx]
                    col++
                    srcIdx += pixelStride
                }
            }
        }
        return out
    }
}

@Composable
fun CameraQrPreview(
    isScanningActive: Boolean,
    isTorchEnabled: Boolean,
    onQrDecoded: (String) -> Unit,
    onCameraUnavailable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnQrDecoded by rememberUpdatedState(onQrDecoded)
    val currentOnCameraUnavailable by rememberUpdatedState(onCameraUnavailable)
    val currentScanningActive by rememberUpdatedState(isScanningActive)

    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(boundCamera, isTorchEnabled) {
        runCatching {
            val cam = boundCamera
            if (cam != null && cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(isTorchEnabled)
            }
        }
        onDispose {}
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(context, lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var lastDecodedPayload: String? = null
        var lastDecodedTimestamp = 0L

        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(1280, 720))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        if (currentScanningActive) {
                            val yBytes = QrFrameDecoder.extractYPlaneBytes(imageProxy)
                            val decoded = if (yBytes != null) {
                                QrFrameDecoder.decodeFromLuminance(
                                    yBytes = yBytes,
                                    width = imageProxy.width,
                                    height = imageProxy.height
                                )
                            } else {
                                null
                            }
                            if (decoded != null) {
                                val now = System.currentTimeMillis()
                                val isCooldownDuplicate =
                                    decoded == lastDecodedPayload && (now - lastDecodedTimestamp) < 2_500L
                                if (!isCooldownDuplicate) {
                                    lastDecodedPayload = decoded
                                    lastDecodedTimestamp = now
                                    ContextCompat.getMainExecutor(context).execute {
                                        currentOnQrDecoded(decoded)
                                    }
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                cameraProvider.unbindAll()
                val selector = CameraSelector.DEFAULT_BACK_CAMERA
                if (!cameraProvider.hasCamera(selector)) {
                    currentOnCameraUnavailable()
                } else {
                    boundCamera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        analysis
                    )
                }
            } catch (_: Exception) {
                currentOnCameraUnavailable()
            }
        }

        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching {
                boundCamera?.cameraControl?.enableTorch(false)
                if (cameraProviderFuture.isDone) {
                    cameraProviderFuture.get().unbindAll()
                }
            }
            boundCamera = null
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )
        ScannerViewfinderOverlay(modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun ScannerViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val frameSize = minOf(size.width, size.height) * 0.64f
        val left = (size.width - frameSize) / 2f
        val top = (size.height - frameSize) / 2f
        val frameRect = Rect(left, top, left + frameSize, top + frameSize)
        val cornerRadius = 22.dp.toPx()

        val cutoutPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = frameRect,
                    cornerRadius = CornerRadius(cornerRadius, cornerRadius)
                )
            )
        }
        clipPath(cutoutPath, clipOp = ClipOp.Difference) {
            drawRect(color = MoroccanNavy.copy(alpha = 0.62f))
        }

        drawRoundRect(
            color = ZelligeArchGold.copy(alpha = 0.35f),
            topLeft = frameRect.topLeft,
            size = frameRect.size,
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            style = Stroke(width = 1.5.dp.toPx())
        )

        val bracketLen = 28.dp.toPx()
        val strokeWidth = 4.dp.toPx()
        val cap = StrokeCap.Round
        val corners = listOf(
            // Top-left
            Triple(Offset(left, top + bracketLen), Offset(left, top), Offset(left + bracketLen, top)),
            // Top-right
            Triple(
                Offset(frameRect.right - bracketLen, top),
                Offset(frameRect.right, top),
                Offset(frameRect.right, top + bracketLen)
            ),
            // Bottom-left
            Triple(
                Offset(left, frameRect.bottom - bracketLen),
                Offset(left, frameRect.bottom),
                Offset(left + bracketLen, frameRect.bottom)
            ),
            // Bottom-right
            Triple(
                Offset(frameRect.right - bracketLen, frameRect.bottom),
                Offset(frameRect.right, frameRect.bottom),
                Offset(frameRect.right, frameRect.bottom - bracketLen)
            )
        )
        corners.forEach { (start, corner, end) ->
            drawLine(
                color = ZelligeTerracottaStart,
                start = start,
                end = corner,
                strokeWidth = strokeWidth,
                cap = cap
            )
            drawLine(
                color = ZelligeTerracottaStart,
                start = corner,
                end = end,
                strokeWidth = strokeWidth,
                cap = cap
            )
        }
    }
}
