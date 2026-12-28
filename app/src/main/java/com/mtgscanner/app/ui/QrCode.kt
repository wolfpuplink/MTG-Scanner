package com.mtgscanner.app.ui

import androidx.camera.core.ImageAnalysis
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.util.concurrent.Executors

/** Dark on white in every theme, as scanners expect. */
@Composable
internal fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val squares = remember(text) { Encoder.encode(text, ErrorCorrectionLevel.M).matrix }
    Canvas(
        modifier.semantics { contentDescription = description }.aspectRatio(1f).background(Color.White, RoundedCornerShape(12.dp)).padding(16.dp),
    ) {
        val side = size.width / squares.width
        for (y in 0 until squares.height) for (x in 0 until squares.width) {
            // Slightly too big, as there would be hairlines between them otherwise.
            if (squares.get(x, y).toInt() == 1) drawRect(Color.Black, Offset(x * side, y * side), Size(side + 0.5f, side + 0.5f))
        }
    }
}

/** What the QR code in a picture says, if there is one. [luma] is how bright each pixel is, in rows of [stride]. */
internal fun readQr(luma: ByteArray, stride: Int, width: Int, height: Int): String? = try {
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(luma, stride, height, 0, 0, width, height, false)))).text
} catch (e: ReaderException) {
    null
}

/** The camera, until [onFound] has had something it likes. It's told on the main thread, for every frame with a QR code. */
@Composable
internal fun QrCamera(modifier: Modifier = Modifier, onFound: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val found by rememberUpdatedState(onFound)
    val controller = remember { LifecycleCameraController(context).apply { setEnabledUseCases(CameraController.IMAGE_ANALYSIS) } }
    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        controller.setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        controller.setImageAnalysisAnalyzer(executor) { image ->
            val text = image.use {
                val plane = it.planes[0]
                val luma = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
                // The last row may be cut short.
                readQr(luma.copyOf(maxOf(luma.size, plane.rowStride * it.height)), plane.rowStride, it.width, it.height)
            }
            if (text != null) ContextCompat.getMainExecutor(context).execute { found(text) }
        }
        controller.bindToLifecycle(owner)
        onDispose { controller.clearImageAnalysisAnalyzer(); controller.unbind(); executor.shutdown() }
    }
    AndroidView(factory = { PreviewView(it).apply { this.controller = controller } }, modifier = modifier)
}
