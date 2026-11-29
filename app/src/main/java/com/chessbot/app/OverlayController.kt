package com.chessbot.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.roundToInt
import kotlin.math.sqrt

class OverlayController(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var hud: TextView? = null
    private var hudParams: WindowManager.LayoutParams? = null
    private var boardView: BoardOverlayView? = null
    private var boardParams: WindowManager.LayoutParams? = null
    private var hudHideRunnable: Runnable? = null

    @Volatile
    var hudOverlapsBoard = false
        private set

    private var boardTop = Float.MAX_VALUE

    val isHudVisible: Boolean
        get() = hud?.visibility == View.VISIBLE

    private val statusBarHeight: Int by lazy {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(24)
    }

    private fun dp(v: Int): Int =
        (context.resources.displayMetrics.density * v).roundToInt()

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    private fun ensureHud() {
        if (hud != null) return
        val tv = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(0xCC101418.toInt())
                setStroke(dp(1), 0x6642A5F5)
            }
            maxLines = 5
            visibility = View.GONE
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeight + dp(4)
        }
        hud = tv
        hudParams = p
        try {
            wm.addView(tv, p)
        } catch (_: Throwable) {
            hud = null
            hudParams = null
        }
    }

    private fun ensureBoard() {
        if (boardView != null) return
        val v = BoardOverlayView(context)
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        boardView = v
        boardParams = p
        try {
            wm.addView(v, p)
        } catch (_: Throwable) {
            boardView = null
            boardParams = null
        }
    }

    fun showHud(text: String, autoHideMs: Long = 2500) {
        runOnMain {
            ensureHud()
            val tv = hud ?: return@runOnMain
            tv.text = text
            tv.visibility = View.VISIBLE
            refreshHudOverlap()
            hudHideRunnable?.let { handler.removeCallbacks(it) }
            hudHideRunnable = null
            if (autoHideMs > 0) {
                val r = Runnable { tv.visibility = View.GONE }
                hudHideRunnable = r
                handler.postDelayed(r, autoHideMs)
            }
        }
    }

    fun setHudVisible(visible: Boolean) {
        runOnMain {
            hud?.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    fun showArrow(from: PointF, to: PointF) {
        runOnMain {
            ensureBoard()
            boardView?.setArrow(from, to)
        }
    }

    fun clearArrow() {
        runOnMain {
            boardView?.clearArrow()
        }
    }

    fun beginCalibration(onTap: (Float, Float) -> Unit) {
        runOnMain {
            ensureBoard()
            val v = boardView ?: return@runOnMain
            val p = boardParams ?: return@runOnMain
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            try {
                wm.updateViewLayout(v, p)
            } catch (_: Throwable) {
            }
            v.calibrationMode = true
            v.onTap = onTap
            v.clearMarkers()
        }
    }

    fun addMarker(point: PointF) {
        runOnMain {
            boardView?.addMarker(point)
        }
    }

    fun endCalibration() {
        runOnMain {
            val v = boardView ?: return@runOnMain
            val p = boardParams ?: return@runOnMain
            v.calibrationMode = false
            v.onTap = null
            v.clearMarkers()
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            try {
                wm.updateViewLayout(v, p)
            } catch (_: Throwable) {
            }
        }
    }

    fun updateHudPlacement(board: RectF) {
        runOnMain {
            ensureHud()
            val p = hudParams ?: return@runOnMain
            boardTop = board.top
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.y = statusBarHeight + dp(4)
            refreshHudOverlap()
            hud?.let {
                try {
                    wm.updateViewLayout(it, p)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun refreshHudOverlap() {
        val tv = hud ?: return
        val screenWidth = try {
            wm.maximumWindowMetrics.bounds.width()
        } catch (_: Throwable) {
            context.resources.displayMetrics.widthPixels
        }
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            (screenWidth - dp(16)).coerceAtLeast(1),
            View.MeasureSpec.AT_MOST
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        tv.measure(widthSpec, heightSpec)
        val hudBottom = statusBarHeight + dp(4) + tv.measuredHeight
        hudOverlapsBoard = boardTop < hudBottom + dp(4)
    }

    fun destroy() {
        runOnMain {
            hudHideRunnable?.let { handler.removeCallbacks(it) }
            hudHideRunnable = null
            hud?.let {
                try {
                    wm.removeView(it)
                } catch (_: Throwable) {
                }
            }
            boardView?.let {
                try {
                    wm.removeView(it)
                } catch (_: Throwable) {
                }
            }
            hud = null
            hudParams = null
            boardView = null
            boardParams = null
            boardTop = Float.MAX_VALUE
            hudOverlapsBoard = false
        }
    }
}

class BoardOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC2196F3.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 10f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC2196F3.toInt()
        style = Paint.Style.FILL
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFC107.toInt()
        style = Paint.Style.FILL
    }
    private val markerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }

    private val markers = ArrayList<PointF>()
    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var hasArrow = false
    private val location = IntArray(2)

    var calibrationMode = false
    var onTap: ((Float, Float) -> Unit)? = null

    fun setArrow(from: PointF, to: PointF) {
        startX = from.x
        startY = from.y
        endX = to.x
        endY = to.y
        hasArrow = true
        invalidate()
    }

    fun clearArrow() {
        hasArrow = false
        invalidate()
    }

    fun addMarker(point: PointF) {
        markers.add(point)
        invalidate()
    }

    fun clearMarkers() {
        markers.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(location)
        val ox = location[0].toFloat()
        val oy = location[1].toFloat()

        for (m in markers) {
            canvas.drawCircle(m.x - ox, m.y - oy, 8f * density, markerPaint)
            canvas.drawCircle(m.x - ox, m.y - oy, 8f * density, markerStroke)
        }

        if (!hasArrow) return

        val x1 = startX - ox
        val y1 = startY - oy
        val x2 = endX - ox
        val y2 = endY - oy
        val dx = x2 - x1
        val dy = y2 - y1
        val len = sqrt(dx * dx + dy * dy)
        if (len < 1f) return

        val ux = dx / len
        val uy = dy / len
        val sx = x1 + ux * 10f * density
        val sy = y1 + uy * 10f * density
        val ex = x2 - ux * 4f * density
        val ey = y2 - uy * 4f * density
        canvas.drawLine(sx, sy, ex, ey, arrowPaint)

        val headLen = 22f * density
        val headW = 12f * density
        val bx = ex - ux * headLen
        val by = ey - uy * headLen
        val path = Path()
        path.moveTo(ex, ey)
        path.lineTo(bx - uy * headW, by + ux * headW)
        path.lineTo(bx + uy * headW, by - ux * headW)
        path.close()
        canvas.drawPath(path, headPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!calibrationMode) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            onTap?.invoke(event.rawX, event.rawY)
        }
        return true
    }
}
