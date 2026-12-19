package com.example.live

import android.content.Context
import com.example.profile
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
    private val mood = context.profile().getInt("tone",0).coerceIn(0,5)
    override fun onDraw(canvas: Canvas) {
        com.example.pixelFace(canvas, width.toFloat(), mood, tick, phase)
    }
}
