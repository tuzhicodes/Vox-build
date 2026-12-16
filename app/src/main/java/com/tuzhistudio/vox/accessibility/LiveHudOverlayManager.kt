package com.tuzhistudio.vox.accessibility

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

enum class HudTone {
    IDLE,
    LISTENING,
    THINKING,
    EXECUTING,
    IGNORED,
    BLOCKED,
    SUCCESS
}

class LiveHudOverlayManager(
    private val context: Context,
    private val onStopRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var circleView: TextView? = null
    private var circleParams: WindowManager.LayoutParams? = null

    private var subtitleView: TextView? = null
    private var subtitleParams: WindowManager.LayoutParams? = null
    private var subtitleHideRunnable: Runnable? = null

    private var stopBarView: LinearLayout? = null
    private var stopBarParams: WindowManager.LayoutParams? = null
    private var stopBarHideRunnable: Runnable? = null
    private var touchCatcher: View? = null
    private var touchCatcherParams: WindowManager.LayoutParams? = null
    private var stopBarVisible = false

    private var visualizerView: GestureVisualizerView? = null

    fun attach() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post { ensureVisualizerView() }
    }

    fun detach() {
        handler.post {
            subtitleHideRunnable?.let { handler.removeCallbacks(it) }
            stopBarHideRunnable?.let { handler.removeCallbacks(it) }
            removeStopBarAndCatcher()
            runCatching { subtitleView?.let { windowManager.removeViewImmediate(it) } }
            runCatching { circleView?.let { windowManager.removeViewImmediate(it) } }
            runCatching { visualizerView?.let { windowManager.removeViewImmediate(it) } }
            subtitleView = null
            subtitleParams = null
            circleView = null
            circleParams = null
            visualizerView = null
        }
    }

    fun updateStatus(
        title: String,
        subtitle: String,
        tone: HudTone,
        showStop: Boolean,
        autoHideMs: Long? = null
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post {
            showCircle()
            applyTone(tone)
            setCursorVisible(true)

            when (tone) {
                HudTone.THINKING, HudTone.EXECUTING -> {
                    hideSubtitle()
                }
                HudTone.LISTENING -> {
                    showSubtitle(subtitle.ifBlank { "Listening..." }, null)
                }
                else -> {
                    if (subtitle.isNotBlank()) {
                        showSubtitle(subtitle, autoHideMs ?: 8000L)
                    } else {
                        hideSubtitle()
                    }
                }
            }
            title.hashCode()
            showStop.hashCode()
        }
    }

    fun showAssistantMessage(text: String, durationMs: Long = 9000L) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post {
            showCircle()
            setCursorVisible(true)
            if (text.isBlank()) hideSubtitle() else showSubtitle(text, durationMs)
        }
    }

    fun showHud() {
        handler.post {
            showCircle()
            setCursorVisible(true)
        }
    }

    fun hideHud() {
        handler.post {
            subtitleHideRunnable?.let { handler.removeCallbacks(it) }
            stopBarHideRunnable?.let { handler.removeCallbacks(it) }
            hideStopBar()
            subtitleView?.visibility = View.GONE
            circleView?.visibility = View.GONE
            setCursorVisible(false)
        }
    }

    fun showTapHighlight(x: Float, y: Float, isLongPress: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post {
            ensureVisualizerView()
            visualizerView?.setCursorVisible(true)
            visualizerView?.showTap(x, y, isLongPress)
        }
    }

    fun showStrokeTrail(points: List<Pair<Float, Float>>, durationMs: Long = 320L) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || points.size < 2) return
        handler.post {
            ensureVisualizerView()
            visualizerView?.setCursorVisible(true)
            visualizerView?.showStroke(points, durationMs)
        }
    }

    fun moveCursorTo(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post {
            ensureVisualizerView()
            visualizerView?.setCursorVisible(true)
            visualizerView?.moveCursorTo(x, y)
        }
    }

    private fun setCursorVisible(visible: Boolean) {
        ensureVisualizerView()
        visualizerView?.setCursorVisible(visible)
    }

    private fun showCircle() {
        ensureCircle()
        circleView?.visibility = View.VISIBLE
    }

    private fun applyTone(tone: HudTone) {
        val color = when (tone) {
            HudTone.LISTENING -> Color.parseColor("#3ED6C8")
            HudTone.THINKING -> Color.parseColor("#F5A97F")
            HudTone.EXECUTING -> Color.parseColor("#B79CFF")
            HudTone.IGNORED -> Color.parseColor("#8FB4FF")
            HudTone.BLOCKED -> Color.parseColor("#E55B6B")
            HudTone.SUCCESS -> Color.parseColor("#28C788")
            HudTone.IDLE -> Color.parseColor("#B79CFF")
        }
        (circleView?.background as? GradientDrawable)?.setStroke(dp(2), color)
    }

    private fun ensureCircle() {
        if (circleView != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val size = dp(58)
        val metrics = context.resources.displayMetrics
        val circle = TextView(context).apply {
            text = "V"
            setTextColor(Color.parseColor("#F4F1FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F2111722"))
                setStroke(dp(2), Color.parseColor("#B79CFF"))
            }
            contentDescription = "Vox assistant. Tap for stop controls."
        }

        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (metrics.widthPixels - size - dp(14)).coerceAtLeast(dp(8))
            y = (metrics.heightPixels / 3).coerceAtLeast(dp(30))
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        val touchSlop = dp(6)

        circle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && hypot(dx, dy) > touchSlop) moved = true
                    if (moved) {
                        params.x = (startX + dx.toInt()).coerceIn(0, metrics.widthPixels - size)
                        params.y = (startY + dy.toInt()).coerceIn(0, metrics.heightPixels - size)
                        runCatching { windowManager.updateViewLayout(circle, params) }
                        updateSubtitlePosition()
                        updateStopBarPosition()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP) {
                        toggleStopBar()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(circle, params)
            circleView = circle
            circleParams = params
        }
    }

    private fun ensureSubtitle() {
        if (subtitleView != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val width = dp(264)
        val view = TextView(context).apply {
            setTextColor(Color.parseColor("#F4F1FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F2111722"))
                setStroke(dp(1), Color.parseColor("#66B79CFF"))
            }
        }
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        runCatching {
            windowManager.addView(view, params)
            subtitleView = view
            subtitleParams = params
            updateSubtitlePosition()
        }
    }

    private fun showSubtitle(text: String, durationMs: Long?) {
        ensureSubtitle()
        val view = subtitleView ?: return
        subtitleHideRunnable?.let { handler.removeCallbacks(it) }
        view.text = text
        view.visibility = View.VISIBLE
        updateSubtitlePosition()

        if (durationMs != null) {
            val message = text
            val runnable = Runnable {
                if (subtitleView?.text?.toString() == message) {
                    subtitleView?.visibility = View.GONE
                }
            }
            subtitleHideRunnable = runnable
            handler.postDelayed(runnable, durationMs)
        }
    }

    private fun hideSubtitle() {
        subtitleHideRunnable?.let { handler.removeCallbacks(it) }
        subtitleView?.visibility = View.GONE
    }

    private fun updateSubtitlePosition() {
        val circle = circleParams ?: return
        val params = subtitleParams ?: return
        val metrics = context.resources.displayMetrics
        val width = params.width
        if (width <= 0) return
        params.x = (circle.x + circle.width / 2 - width / 2)
            .coerceIn(dp(8), (metrics.widthPixels - width - dp(8)).coerceAtLeast(dp(8)))
        var y = circle.y + circle.height + dp(10)
        if (y + dp(120) > metrics.heightPixels) {
            y = (circle.y - dp(120)).coerceAtLeast(dp(24))
        }
        params.y = y
        runCatching { subtitleView?.let { windowManager.updateViewLayout(it, params) } }
    }

    private fun toggleStopBar() {
        if (stopBarVisible) hideStopBar() else showStopBar()
    }

    private fun showStopBar() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        hideStopBar()
        ensureTouchCatcher()
        ensureStopBar()
        stopBarView?.visibility = View.VISIBLE
        stopBarVisible = true
        updateStopBarPosition()
        bringCircleToFront()

        stopBarHideRunnable?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { hideStopBar() }
        stopBarHideRunnable = runnable
        handler.postDelayed(runnable, 8000L)
    }

    private fun hideStopBar() {
        stopBarHideRunnable?.let { handler.removeCallbacks(it) }
        stopBarHideRunnable = null
        removeStopBarAndCatcher()
        stopBarVisible = false
    }

    private fun removeStopBarAndCatcher() {
        runCatching { stopBarView?.let { windowManager.removeViewImmediate(it) } }
        runCatching { touchCatcher?.let { windowManager.removeViewImmediate(it) } }
        stopBarView = null
        stopBarParams = null
        touchCatcher = null
        touchCatcherParams = null
    }

    private fun ensureTouchCatcher() {
        if (touchCatcher != null) return
        val catcher = View(context).apply {
            isClickable = true
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    hideStopBar()
                }
                true
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            windowManager.addView(catcher, params)
            touchCatcher = catcher
            touchCatcherParams = params
        }
    }

    private fun ensureStopBar() {
        if (stopBarView != null) return
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F2E55B6B"))
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            setOnClickListener {
                hideStopBar()
                onStopRequested()
            }
        }

        val title = TextView(context).apply {
            text = "STOP AI"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
        }
        val hint = TextView(context).apply {
            text = "tap outside to hide"
            setTextColor(Color.parseColor("#F4F1FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            gravity = Gravity.CENTER
        }
        bar.addView(title)
        bar.addView(hint)

        val params = WindowManager.LayoutParams(
            dp(150),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        runCatching {
            windowManager.addView(bar, params)
            stopBarView = bar
            stopBarParams = params
        }
    }

    private fun updateStopBarPosition() {
        val circle = circleParams ?: return
        val params = stopBarParams ?: return
        val metrics = context.resources.displayMetrics
        val width = params.width
        params.x = (circle.x + circle.width / 2 - width / 2)
            .coerceIn(dp(8), (metrics.widthPixels - width - dp(8)).coerceAtLeast(dp(8)))
        var y = circle.y + circle.height + dp(10)
        if (y + dp(70) > metrics.heightPixels) {
            y = (circle.y - dp(70)).coerceAtLeast(dp(24))
        }
        params.y = y
        runCatching { stopBarView?.let { windowManager.updateViewLayout(it, params) } }
    }

    private fun bringCircleToFront() {
        val circle = circleView ?: return
        val params = circleParams ?: return
        runCatching {
            windowManager.removeViewImmediate(circle)
            windowManager.addView(circle, params)
        }
    }

    private fun ensureVisualizerView() {
        if (visualizerView != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val view = GestureVisualizerView(context)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            windowManager.addView(view, params)
            visualizerView = view
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    private class GestureVisualizerView(context: Context) : View(context) {
        private data class TapPulse(
            val x: Float,
            val y: Float,
            val isLongPress: Boolean,
            val createdAt: Long
        )

        private data class StrokePulse(
            val path: Path,
            val createdAt: Long
        )

        private val taps = mutableListOf<TapPulse>()
        private val strokes = mutableListOf<StrokePulse>()
        private val durationMs = 750L

        private var cursorVisible = false
        private var cursorInitialized = false
        private var cursorX = 0f
        private var cursorY = 0f
        private var cursorStartX = 0f
        private var cursorStartY = 0f
        private var cursorTargetX = 0f
        private var cursorTargetY = 0f
        private var cursorMoveStart = 0L
        private var cursorMoveDuration = 180L
        private var cursorPathMeasure: PathMeasure? = null
        private var cursorPathStart = 0L
        private var cursorPathDuration = 0L
        private val density = resources.displayMetrics.density.coerceAtLeast(1f)

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            color = Color.parseColor("#3ED6C8")
        }

        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#553ED6C8")
        }

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.parseColor("#3ED6C8")
        }

        private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#FF0B0B10")
        }

        private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#B79CFF")
        }

        private val cursorGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#33B79CFF")
        }

        private val cursorPath = Path().apply {
            moveTo(0f, 0f)
            cubicTo(2f, 11f, 4f, 22f, 6f, 34f)
            lineTo(13f, 27f)
            lineTo(19f, 41f)
            lineTo(26f, 37f)
            lineTo(20f, 24f)
            lineTo(31f, 24f)
            close()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (!cursorInitialized && w > 0 && h > 0) {
                cursorX = w / 2f
                cursorY = h / 2f
                cursorStartX = cursorX
                cursorStartY = cursorY
                cursorTargetX = cursorX
                cursorTargetY = cursorY
                cursorInitialized = true
            }
        }

        fun setCursorVisible(visible: Boolean) {
            if (cursorVisible == visible) {
                if (visible) invalidate()
                return
            }
            cursorVisible = visible
            if (visible && !cursorInitialized && width > 0 && height > 0) {
                cursorX = width / 2f
                cursorY = height / 2f
                cursorStartX = cursorX
                cursorStartY = cursorY
                cursorTargetX = cursorX
                cursorTargetY = cursorY
                cursorInitialized = true
            }
            invalidate()
        }

        fun moveCursorTo(x: Float, y: Float) {
            cursorPathMeasure = null
            if (!cursorInitialized) {
                cursorX = x
                cursorY = y
                cursorStartX = x
                cursorStartY = y
                cursorTargetX = x
                cursorTargetY = y
                cursorInitialized = true
            } else {
                cursorStartX = cursorX
                cursorStartY = cursorY
                cursorTargetX = x
                cursorTargetY = y
            }
            val distance = hypot(x - cursorStartX, y - cursorStartY)
            cursorMoveDuration = (distance * 0.45f).toLong().coerceIn(110L, 420L)
            cursorMoveStart = SystemClock.uptimeMillis()
            cursorVisible = true
            invalidate()
        }

        fun showTap(x: Float, y: Float, isLongPress: Boolean) {
            taps.add(TapPulse(x, y, isLongPress, System.currentTimeMillis()))
            moveCursorTo(x, y)
            invalidate()
        }

        fun showStroke(points: List<Pair<Float, Float>>, durationMs: Long) {
            val path = Path().apply {
                moveTo(points.first().first, points.first().second)
                for (i in 1 until points.size) {
                    lineTo(points[i].first, points[i].second)
                }
            }
            strokes.add(StrokePulse(path, System.currentTimeMillis()))
            cursorPathMeasure = PathMeasure(path, false)
            cursorPathStart = SystemClock.uptimeMillis()
            cursorPathDuration = durationMs.coerceIn(140L, 2500L)
            cursorVisible = true
            cursorInitialized = true
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val now = System.currentTimeMillis()
            taps.removeAll { now - it.createdAt > durationMs }
            strokes.removeAll { now - it.createdAt > durationMs }

            for (tap in taps) {
                val progress = ((now - tap.createdAt).toFloat() / durationMs).coerceIn(0f, 1f)
                val alpha = ((1f - progress) * 210).toInt()
                val radius = (if (tap.isLongPress) 38f else 24f) + progress * 34f
                ringPaint.alpha = alpha
                ringPaint.color = if (tap.isLongPress) Color.parseColor("#F5A97F") else Color.parseColor("#3ED6C8")
                dotPaint.alpha = (alpha * 0.35f).toInt()
                canvas.drawCircle(tap.x, tap.y, radius * 0.45f, dotPaint)
                canvas.drawCircle(tap.x, tap.y, radius, ringPaint)
            }

            for (s in strokes) {
                val progress = ((now - s.createdAt).toFloat() / durationMs).coerceIn(0f, 1f)
                strokePaint.alpha = ((1f - progress) * 200).toInt()
                canvas.drawPath(s.path, strokePaint)
            }

            if (cursorVisible) {
                val measure = cursorPathMeasure
                if (measure != null && measure.length > 0f) {
                    val elapsed = (SystemClock.uptimeMillis() - cursorPathStart).toFloat()
                    val t = (elapsed / cursorPathDuration).coerceIn(0f, 1f)
                    val position = FloatArray(2)
                    val tangent = FloatArray(2)
                    measure.getPosTan(measure.length * t, position, tangent)
                    cursorX = position[0]
                    cursorY = position[1]
                    if (t >= 1f) {
                        cursorStartX = cursorX
                        cursorStartY = cursorY
                        cursorTargetX = cursorX
                        cursorTargetY = cursorY
                        cursorPathMeasure = null
                    } else {
                        postInvalidateOnAnimation()
                    }
                } else {
                    val elapsed = (SystemClock.uptimeMillis() - cursorMoveStart).toFloat()
                    val t = (elapsed / cursorMoveDuration).coerceIn(0f, 1f)
                    val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                    cursorX = cursorStartX + (cursorTargetX - cursorStartX) * eased
                    cursorY = cursorStartY + (cursorTargetY - cursorStartY) * eased
                    if (t < 1f) postInvalidateOnAnimation()
                }

                canvas.save()
                canvas.translate(cursorX, cursorY)
                canvas.scale(density, density)
                canvas.drawCircle(1.5f, 3f, 12f, cursorGlowPaint)
                canvas.drawPath(cursorPath, cursorFillPaint)
                canvas.drawPath(cursorPath, cursorStrokePaint)
                canvas.restore()
            }

            if (taps.isNotEmpty() || strokes.isNotEmpty()) {
                postInvalidateOnAnimation()
            }
        }
    }
}
