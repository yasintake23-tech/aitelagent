package com.example.live

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.view.View
import android.view.WindowManager
import android.view.Gravity

/** Non-touchable visual feedback, restricted to actual dispatched device gestures. */
internal object LiveFinger {
    var origin: (() -> Pair<Float,Float>)? = null
    private var remove: (() -> Unit)? = null
    fun show(context: Context, path: Path, duration: Long) {
        remove?.invoke()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val measure = PathMeasure(path, false)
        val position = FloatArray(2)
        val density = context.resources.displayMetrics.density
        val start = android.graphics.RectF().also { path.computeBounds(it, true) }
        val home = origin?.invoke()
        val view = object : View(context) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            init { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
            var progress = 0f
            override fun onDraw(canvas: Canvas) {
                if (!measure.getPosTan(measure.length * progress, position, null)) { position[0] = start.left; position[1] = start.top }
                val targetX = position[0]; val targetY = position[1]
                val approach = (progress * 5).coerceAtMost(1f)
                val blend = android.view.animation.OvershootInterpolator(0.55f).getInterpolation(approach)
                val x = (home?.first ?: targetX)*(1-blend)+targetX*blend
                val y = (home?.second ?: targetY)*(1-blend)+targetY*blend
                paint.color = 0x55419EFF
                canvas.drawCircle(x, y, 19*density, paint)
                paint.color = 0xFF51ACFF.toInt()
                canvas.drawCircle(x, y, 5*density, paint)
                // The fingertip is the touch coordinate; the palm trails it.
                canvas.save()
                canvas.translate(x, y)
                val squeeze = kotlin.math.sin(progress * 3.141593f)
                canvas.scale(density*(1+.09f*squeeze), density*(1-.28f*squeeze))
                val hand = Path().apply {
                    moveTo(-3f, 3f); quadTo(-3f, -1f, 0f, -1f)
                    quadTo(3f, -1f, 3f, 3f); lineTo(3f, 13f)
                    quadTo(7f, 10f, 9f, 15f); quadTo(13f, 12f, 15f, 17f)
                    quadTo(19f, 15f, 20f, 20f); lineTo(19f, 29f)
                    quadTo(17f, 34f, 10f, 34f); lineTo(5f, 34f)
                    quadTo(1f, 31f, -2f, 27f); lineTo(-8f, 19f)
                    quadTo(-10f, 15f, -6f, 15f); lineTo(-3f, 18f); close()
                }
                paint.color = 0xCC319DFF.toInt(); canvas.drawPath(hand, paint)
                paint.color = 0xFFE5F3FF.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.2f
                canvas.drawPath(hand, paint); paint.style = Paint.Style.FILL
                canvas.restore()
                paint.strokeWidth = 2*density; paint.style = Paint.Style.STROKE
                canvas.drawCircle(x, y, 13*density, paint)
                paint.style = Paint.Style.FILL
            }
        }
        val params = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT }
        val animator = ValueAnimator.ofFloat(0f, 1f).apply { this.duration = duration.coerceAtLeast(240); interpolator = android.view.animation.LinearInterpolator(); addUpdateListener { view.progress = it.animatedValue as Float; view.invalidate() } }
        if (runCatching { wm.addView(view, params) }.isFailure) return
        remove = { animator.cancel(); runCatching { wm.removeViewImmediate(view) }; remove = null }
        animator.start()
        view.postDelayed({ if (view.isAttachedToWindow) remove?.invoke() }, duration.coerceAtLeast(240)+120)
    }
    fun close() { remove?.invoke() }
}
