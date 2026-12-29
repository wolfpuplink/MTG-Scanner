package com.mtgscanner.app

import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.camera.core.CameraInfo
import androidx.camera.view.LifecycleCameraController
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.scan.CameraTurn
import com.mtgscanner.app.scan.ParsedCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Frames are read on the camera's thread, where most of CameraX can't be used. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoScanTest {
    private val app = ApplicationProvider.getApplicationContext<MtgApp>()

    private fun <T> onCameraThread(block: () -> T): T {
        val thread = Executors.newSingleThreadExecutor()
        try { return thread.submit(Callable { block() }).get() } finally { thread.shutdown() }
    }

    /** A camera whose sensor is mounted at 90°, as on nearly every phone. */
    private val camera = Proxy.newProxyInstance(CameraInfo::class.java.classLoader, arrayOf(CameraInfo::class.java)) { _, method, args ->
        check(method.name == "getSensorRotationDegrees")
        (90 - (args?.first() as Int) * 90).mod(360)
    } as CameraInfo

    @Test fun `the turn can be worked out on the camera's thread`() {
        val controller = LifecycleCameraController(app)
        val refused = runCatching { onCameraThread { controller.cameraInfo } }.exceptionOrNull()
        assertTrue("asking directly is refused, which is what stopped auto scan", (refused as? ExecutionException)?.cause is IllegalStateException)

        val turn = CameraTurn { controller.cameraInfo }
        assertEquals(0, onCameraThread { turn.of(Surface.ROTATION_0, 90) })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("still fine before the camera has started", 0, onCameraThread { turn.of(Surface.ROTATION_0, 90) })
    }

    @Test fun `the camera is asked for once, on the main thread, and then used`() {
        val askedOnMain = mutableListOf<Boolean>()
        val answers = ArrayDeque(listOf(null, camera))
        val turn = CameraTurn { askedOnMain += Looper.myLooper() == Looper.getMainLooper(); answers.removeFirst() }
        repeat(3) {
            onCameraThread { turn.of(Surface.ROTATION_0, 90) }
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals("asked again only while there's no camera", listOf(true, true), askedOnMain)
        assertEquals("held as the screen is", 0, onCameraThread { turn.of(Surface.ROTATION_0, 90) })
        assertEquals("the screen stayed upright but the phone was turned", 90, onCameraThread { turn.of(Surface.ROTATION_0, 0) })
        assertEquals("a tablet on its side", 0, onCameraThread { turn.of(Surface.ROTATION_90, 0) })
    }

    @Test fun `two frames of a card are enough to look it up`() {
        SystemClock.setCurrentTimeMillis(10_000)
        startMlKit(app)
        val vm = ScannerViewModel(app)
        val frame = ParsedCard(listOf("Llanowar Elves"), listOf("168/269 C", "DOM • EN"))
        onCameraThread { vm.onFrame(frame) }
        assertEquals(UiState.Idle, vm.state.value)
        onCameraThread { vm.onFrame(frame) }
        assertEquals("without touching the button", UiState.Working, vm.state.value)
    }
}
