package com.chessbot.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class BotAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: BotAccessibilityService? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: OverlayController? = null
    private var botJob: Job? = null
    private var calibrationJob: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastScreenshotSuccessAt = 0L
    @Volatile
    private var botGeneration = 0

    val screenBounds: Rect
        get() = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (overlay == null) overlay = OverlayController(this)

        BotState.serviceConnected.value = true
        BotState.calibrated.value = Prefs.loadCalibration(this)?.valid() == true
        BotState.status.value = "Layanan aksesibilitas aktif"
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        stopBot(updateState = false)
        calibrationJob?.cancel()
        calibrationJob = null
        overlay?.destroy()
        overlay = null
        BotState.serviceConnected.value = false
        BotState.running.value = false
        BotState.engineReady.value = false
        instance = null
        super.onDestroy()
    }

    fun startBot(config: BotConfig) {
        val ov = overlay
        if (ov == null) {
            BotState.status.value = "Layanan aksesibilitas belum siap"
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            BotState.status.value = "Izin 'Tampil di atas aplikasi lain' belum aktif"
            return
        }
        val calib = Prefs.loadCalibration(this)
        if (calib == null || !calib.valid()) {
            BotState.status.value = "Kalibrasi papan dulu (4 pojok)"
            return
        }
        val bounds = screenBounds
        if (calib.screenW != bounds.width() || calib.screenH != bounds.height()) {
            BotState.status.value = "Ukuran layar berubah. Kalibrasi ulang."
            return
        }

        stopBot(updateState = false)
        calibrationJob?.cancel()
        calibrationJob = null
        ov.endCalibration()

        val geometry = BoardGeometry(calib, config.flipped)
        ov.updateHudPlacement(geometry.boardBounds())

        val generation = ++botGeneration
        val runner = BotRunner(this, ov, geometry, config)
        botJob = scope.launch {
            var error: String? = null
            try {
                runner.run()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                error = t.message ?: t.javaClass.simpleName
            } finally {
                runner.close()
                if (generation == botGeneration) {
                    BotState.running.value = false
                    BotState.engineReady.value = false
                    ov.clearArrow()
                    if (error != null) {
                        BotState.status.value = "Error: $error"
                        ov.showHud("Error: $error", 6000)
                    }
                }
            }
        }
    }

    fun stopBot(updateState: Boolean = true) {
        botGeneration++
        botJob?.cancel()
        botJob = null
        overlay?.clearArrow()
        if (updateState) {
            BotState.running.value = false
            BotState.engineReady.value = false
            BotState.status.value = "Dihentikan"
        }
    }

    fun startCalibration(flipped: Boolean) {
        val ov = overlay ?: return
        if (!Settings.canDrawOverlays(this)) {
            BotState.status.value = "Izin overlay belum aktif"
            return
        }

        stopBot(updateState = false)
        BotState.running.value = false
        BotState.engineReady.value = false
        BotState.status.value = "Kalibrasi papan..."
        calibrationJob?.cancel()
        ov.endCalibration()
        val bounds = screenBounds
        val points = ArrayList<PointF>(4)
        val labels = listOf("kiri atas", "kanan atas", "kanan bawah", "kiri bawah")

        calibrationJob = scope.launch {
            for (i in 5 downTo 1) {
                ov.showHud("Buka aplikasi catur. Kalibrasi mulai dalam $i detik", 1100)
                delay(1000)
            }

            ov.showHud("Kalibrasi: ketuk pojok ${labels[0]} area papan", 0)
            ov.beginCalibration { x, y ->
                if (points.size >= 4) return@beginCalibration
                val p = PointF(x, y)
                points.add(p)
                ov.addMarker(p)

                if (points.size < 4) {
                    ov.showHud("Kalibrasi: ketuk pojok ${labels[points.size]} area papan", 0)
                } else {
                    val calib = Calibration(
                        floatArrayOf(
                            points[0].x, points[0].y,
                            points[1].x, points[1].y,
                            points[2].x, points[2].y,
                            points[3].x, points[3].y
                        ),
                        bounds.width(), bounds.height()
                    )
                    Prefs.saveCalibration(this@BotAccessibilityService, calib)
                    ov.endCalibration()
                    val geom = BoardGeometry(calib, flipped)
                    ov.updateHudPlacement(geom.boardBounds())
                    BotState.calibrated.value = true
                    BotState.status.value = "Kalibrasi tersimpan"
                    ov.showHud("Kalibrasi tersimpan • ${bounds.width()}x${bounds.height()}", 4000)
                }
            }
        }
    }

    fun cancelCalibration() {
        calibrationJob?.cancel()
        calibrationJob = null
        overlay?.endCalibration()
        overlay?.showHud("Kalibrasi dibatalkan", 2000)
        BotState.status.value = "Kalibrasi dibatalkan"
    }

    suspend fun captureScreen(): Bitmap? {
        val wait = 1100L - (SystemClock.uptimeMillis() - lastScreenshotSuccessAt)
        if (wait > 0) delay(wait)

        return withTimeoutOrNull(6000) {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : AccessibilityService.TakeScreenshotCallback {
                            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                                lastScreenshotSuccessAt = SystemClock.uptimeMillis()
                                var bmp: Bitmap? = null
                                try {
                                    val buffer = screenshot.hardwareBuffer
                                    val wrapped =
                                        Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                    bmp = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                } catch (_: Throwable) {
                                } finally {
                                    try {
                                        screenshot.hardwareBuffer.close()
                                    } catch (_: Throwable) {
                                    }
                                }
                                if (cont.isActive) cont.resume(bmp)
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun playMove(from: PointF, to: PointF, promotion: Boolean): Boolean {
        if (!tap(from)) return false
        delay(140)
        if (!tap(to)) return false
        if (promotion) {
            delay(450)
            tap(to)
        }
        return true
    }

    private suspend fun tap(point: PointF): Boolean {
        val path = Path().apply { moveTo(point.x, point.y) }
        return withTimeoutOrNull(3000) { dispatchGesturePath(path, 60) } ?: false
    }

    private suspend fun dispatchGesturePath(path: Path, durationMs: Long): Boolean =
        suspendCancellableCoroutine<Boolean> { cont ->
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = try {
                dispatchGesture(
                    gesture,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    mainHandler
                )
            } catch (_: Throwable) {
                false
            }
            if (!dispatched && cont.isActive) cont.resume(false)
        }
}
