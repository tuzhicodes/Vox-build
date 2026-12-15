package com.tuzhistudio.vox.accessibility

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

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

    private var hudContainer: LinearLayout? = null
    private var hudParams: WindowManager.LayoutParams? = null
    private var statusDot: View? = null
    private var statusTitle: TextView? = null
    private var statusSubtitle: TextView? = null
    private var stopButton: TextView? = null

    private var visualizerView: GestureVisualizerView? = null
    private var hideHudRunnable: Runnable? = null

    fun attach() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post { ensureVisualizerView() }
    }

    fun detach() {
        handler.post {
            hideHudRunnable?.let { handler.removeCallbacks(it) }
            runCatching { hudContainer?.let { windowManager.removeViewImmediate(it) } }
            runCatching { visualizerView?.let { windowManager.removeViewImmediate(it) } }
            hudContainer = null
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
            hideHudRunnable?.let { handler.removeCallbacks(it) }
            ensureHudView()

            val dotColor = when (tone) {
                HudTone.LISTENING -> Color.parseColor("#3ED6C8")
                HudTone.THINKING -> Color.parseColor("#F5A97F")
                HudTone.EXECUTING -> Color.parseColor("#3ED6C8")
                HudTone.IGNORED -> Color.parseColor("#8FB4FF")
                HudTone.BLOCKED -> Color.parseColor("#E55B6B")
                HudTone.SUCCESS -> Color.parseColor("#28C788")
                HudTone.IDLE -> Color.parseColor("#8F9FB5")
            }

            (statusDot?.background as? GradientDrawable)?.setColor(dotColor)
            statusTitle?.text = title
            statusSubtitle?.text = subtitle
            statusSubtitle?.visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE
            stopButton?.visibility = if (showStop) View.VISIBLE else View.GONE
            hudContainer?.visibility = View.VISIBLE

            if (autoHideMs != null) {
                val runnable = Runnable { hudContainer?.visibility = View.GONE }
                hideHudRunnable = runnable
                handler.postDelayed(runnable, autoHideMs)
            }
        }
    }

    fun hideHud() {
        handler.post {
            hideHudRunnable?.let { handler.removeCallbacks(it) }
            hudContainer?.visibility = View.GONE
        }
    }

    fun showTapHighlight(x: Float, y: Float, isLongPress: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        handler.post {
            ensureVisualizerView()
            visualizerView?.showTap(x, y, isLongPress)
        }
    }

    fun showStrokeTrail(points: List<Pair<Float, Float>>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || points.size < 2) return
        handler.post {
            ensureVisualizerView()
            visualizerView?.showStroke(points)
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

    private fun ensureHudView() {
        if (hudContainer != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        // Clean borderless matte dark pill
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#EB111722"))
            }
        }

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#3ED6C8"))
            }
        }
        container.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)).apply {
            marginEnd = dp(10)
        })

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val titleView = TextView(context).apply {
            setTextColor(Color.parseColor("#EDF2F8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            paint.isFakeBoldText = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val subView = TextView(context).apply {
            setTextColor(Color.parseColor("#8F9FB5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        textCol.addView(titleView)
        textCol.addView(subView)
        container.addView(
            textCol,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        )

        val stopBtn = TextView(context).apply {
            text = "STOP"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            paint.isFakeBoldText = true
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#E55B6B"))
            }
            setOnClickListener { onStopRequested() }
        }
        container.addView(stopBtn)

        val params = WindowManager.LayoutParams(
            dp(286),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            hudContainer = container
            hudParams = params
            statusDot = dot
            statusTitle = titleView
            statusSubtitle = subView
            stopButton = stopBtn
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

        fun showTap(x: Float, y: Float, isLongPress: Boolean) {
            taps.add(TapPulse(x, y, isLongPress, System.currentTimeMillis()))
            invalidate()
        }

        fun showStroke(points: List<Pair<Float, Float>>) {
            val path = Path().apply {
                moveTo(points.first().first, points.first().second)
                for (i in 1 until points.size) {
                    lineTo(points[i].first, points[i].second)
                }
            }
            strokes.add(StrokePulse(path, System.currentTimeMillis()))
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

            if (taps.isNotEmpty() || strokes.isNotEmpty()) {
                postInvalidateOnAnimation()
            }
        }
    }
}
