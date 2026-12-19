package com.example.live

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.view.View
import android.view.WindowManager
import android.view.Gravity

/** Non-touchable visual feedback, restricted to actual dispatched device gestures. */
internal object LiveFinger {
    private var remove: (() -> Unit)? = null
    fun show(context: Context, path: Path, duration: Long) {
        remove?.invoke()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val measure = PathMeasure(path, false)
        val position = FloatArray(2)
        val density = context.resources.displayMetrics.density
        val start = android.graphics.RectF().also { path.computeBounds(it, true) }
        val view = object : View(context) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            init { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
            var progress = 0f
            override fun onDraw(canvas: Canvas) {
                if (!measure.getPosTan(measure.length * progress, position, null)) { position[0] = start.left; position[1] = start.top }
                val x = position[0]; val y = position[1]
                paint.color = 0x55419EFF
                canvas.drawCircle(x, y, 19*density, paint)
                paint.color = 0xFF51ACFF.toInt()
                canvas.drawCircle(x, y, 7*density, paint)
                paint.strokeWidth = 2*density; paint.style = Paint.Style.STROKE
                canvas.drawCircle(x, y, 13*density, paint)
                paint.style = Paint.Style.FILL
            }
        }
        val params = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT }
        val animator = ValueAnimator.ofFloat(0f, 1f).apply { this.duration = duration.coerceAtLeast(240); addUpdateListener { view.progress = it.animatedValue as Float; view.invalidate() } }
        if (runCatching { wm.addView(view, params) }.isFailure) return
        remove = { animator.cancel(); runCatching { wm.removeViewImmediate(view) }; remove = null }
        animator.start()
        view.postDelayed({ if (view.isAttachedToWindow) remove?.invoke() }, duration.coerceAtLeast(240)+120)
    }
    fun close() { remove?.invoke() }
}
