package com.mtgscanner.app.scan

import android.os.Handler
import android.os.Looper
import androidx.camera.core.CameraInfo
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Works out how far pictures must be turned to match the screen. [of] is for the camera's thread, but CameraX only lets
 * the main thread ask for the camera, so [camera] is called there and its answer kept.
 */
class CameraTurn(private val camera: () -> CameraInfo?) {
    private val main = Handler(Looper.getMainLooper())
    private val asking = AtomicBoolean(false)
    @Volatile private var info: CameraInfo? = null

    /** [held] is the turn CameraX gives with a picture. It's taken as right until the camera is known. */
    fun of(screenRotation: Int, held: Int): Int {
        val known = info
        if (known != null) return turnToScreen(known.getSensorRotationDegrees(screenRotation), held)
        if (asking.compareAndSet(false, true)) main.post {
            try { info = camera() } finally { asking.set(false) }
        }
        return 0
    }
}
