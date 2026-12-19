package com.example.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.view.View
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import kotlin.math.sin
import kotlin.math.cos

/** Decorative state animation, not a microphone amplitude meter. */
internal class LiveOrb(context: Context) : View(context) {
    var phase = "Dinliyor"
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var tick = 0f
    private val animator = ValueAnimator.ofFloat(0f, 6.283185f).apply {
        duration = 1800; repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { tick = it.animatedValue as Float; invalidate() }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y) * .72f
        paint.color = Color.argb(45, 140, 182, 255)
        canvas.drawCircle(x, y, r, paint)
        paint.color = Color.rgb(169, 207, 255)
        if (phase == "Konuşuyor") {
            paint.strokeWidth = r * .16f; paint.strokeCap = Paint.Cap.ROUND
            for (i in -2..2) {
                val h = r * (.2f + .5f * kotlin.math.abs(sin(tick * 2 + i)))
                canvas.drawLine(x + i*r*.3f, y-h, x+i*r*.3f, y+h, paint)
            }
        } else if (phase == "Düşünüyor" || phase == "Uyguluyor") {
            for (i in 0..2) {
                val a = tick + i * 2.094f
                canvas.drawCircle(x+cos(a)*r*.65f, y+sin(a)*r*.65f, r*.16f, paint)
            }
        } else {
            canvas.drawCircle(x, y, r * (.32f + .06f*sin(tick)), paint)
        }
    }
}
