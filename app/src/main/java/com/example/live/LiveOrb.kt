package com.example.live

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.example.colors
import com.example.profile
import kotlin.math.*

internal enum class Reaction {
    LISTEN, THINK, WORK, STRAIN, CONFUSED, ANGRY, TALK, WIN, WAIT, OFFLINE, QUIET
}

internal fun reaction(s: LiveUiState): Reaction = when {
    !s.connected -> Reaction.OFFLINE
    s.approval.isNotEmpty() -> Reaction.WAIT
    s.pushToTalk -> Reaction.LISTEN
    s.userFocus && s.phase == "Dinliyor" -> Reaction.LISTEN
    s.phase == "Adımla seslen" || s.phase == "Mikrofon hazırlanıyor" || s.phase == "Sessiz" -> Reaction.QUIET
    s.phase == "Konuşuyor" -> Reaction.TALK
    s.status == "Görev tamamlandı" && s.phase == "Dinliyor" -> Reaction.WIN
    s.failedAttempts >= 3 -> Reaction.ANGRY
    s.failedAttempts >= 2 || s.status.contains("başarısız") -> Reaction.CONFUSED
    s.waitReason.isNotBlank() -> Reaction.WAIT
    s.failedAttempts == 1 && s.phase in listOf("Düşünüyor", "Uyguluyor") -> Reaction.STRAIN
    s.phase == "Düşünüyor" -> Reaction.THINK
    s.phase == "Uyguluyor" -> Reaction.WORK
    !s.mic -> Reaction.QUIET
    else -> Reaction.LISTEN
}

/**
 * Circular, smooth, animated inspecting face for the floating assistant overlay.
 * Eyes smoothly dart and inspect the screen during thinking/working, lock on the
 * user while push-to-talk is held, and switch to a calm amber halo in silent mode.
 */
internal class LiveOrb(context: Context) : View(context) {
    private val mood = context.profile().getInt("tone", 0).coerceIn(0, 5)
    private val moodAccent = colors[mood].toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val eyeRect = RectF()
    private val mouthPath = Path()
    private val browPath = Path()

    private var mode = Reaction.LISTEN
    private var since = SystemClock.uptimeMillis()
    private var lastFrame = SystemClock.uptimeMillis()
    private var workingSince = 0L
    private var muted = false
    private var silentMode = false
    private var pushToTalk = false
    private var subtitleActive = false
    private var lastSubtitleLen = 0
    private var subtitlePulseUntil = 0L

    // Smoothly interpolated gaze & blink state for natural inspecting movement.
    private var gazeX = 0f
    private var gazeY = 0f
    private var targetGazeX = 0f
    private var targetGazeY = 0f
    private var nextSaccadeAt = 0L
    private var blinkProgress = 0f
    private var blinkClosing = false
    private var nextBlinkAt = SystemClock.uptimeMillis() + 2600L
    private var lookIndex = 0

    // Cached shaders rebuilt only when view size changes.
    private var bodyShader: RadialGradient? = null
    private var glossShader: LinearGradient? = null
    private var lastSize = 0

    fun react(state: LiveUiState) {
        val next = reaction(state)
        val now = SystemClock.uptimeMillis()
        muted = !state.mic
        silentMode = state.silentMode
        pushToTalk = state.pushToTalk
        val subLen = state.subtitle.length
        if (state.silentMode && subLen != lastSubtitleLen && state.subtitle.isNotBlank()) {
            subtitlePulseUntil = now + 900L
        }
        lastSubtitleLen = subLen
        subtitleActive = state.silentMode && now < subtitlePulseUntil

        if (next != Reaction.WORK && next != Reaction.THINK) workingSince = 0L
        else if (workingSince == 0L) workingSince = now
        if (next != mode) {
            mode = next
            since = now
            nextSaccadeAt = now
        }
        invalidate()
    }

    private fun pickNextGaze(current: Reaction, now: Long) {
        if (pushToTalk) {
            targetGazeX = 0f
            targetGazeY = -0.08f
            nextSaccadeAt = now + 450L
            return
        }
        when (current) {
            Reaction.WORK -> {
                // Deliberately scans left-right-down as if inspecting the underlying app screen.
                val stops = arrayOf(
                    -0.78f to 0.35f,
                    0.72f to 0.32f,
                    -0.55f to 0.62f,
                    0.60f to 0.58f,
                    0.05f to 0.45f,
                    -0.65f to -0.05f,
                    0.68f to -0.08f
                )
                val (gx, gy) = stops[lookIndex % stops.size]
                lookIndex++
                targetGazeX = gx
                targetGazeY = gy
                nextSaccadeAt = now + 720L + ((now % 5) * 90L)
            }
            Reaction.THINK -> {
                val stops = arrayOf(
                    -0.52f to -0.52f,
                    0.50f to -0.45f,
                    -0.35f to 0.15f,
                    0.42f to -0.58f,
                    0f to -0.35f
                )
                val (gx, gy) = stops[lookIndex % stops.size]
                lookIndex++
                targetGazeX = gx
                targetGazeY = gy
                nextSaccadeAt = now + 1050L + ((now % 4) * 140L)
            }
            Reaction.CONFUSED -> {
                val stops = arrayOf(-0.65f to -0.2f, 0.72f to 0.18f, -0.45f to 0.38f)
                val (gx, gy) = stops[lookIndex % stops.size]
                lookIndex++
                targetGazeX = gx
                targetGazeY = gy
                nextSaccadeAt = now + 680L
            }
            Reaction.WAIT -> {
                targetGazeX = sin(now / 700f) * 0.48f
                targetGazeY = -0.12f
                nextSaccadeAt = now + 850L
            }
            Reaction.TALK, Reaction.WIN -> {
                targetGazeX = sin(now / 900f) * 0.25f
                targetGazeY = -0.05f + cos(now / 1100f) * 0.1f
                nextSaccadeAt = now + 900L
            }
            Reaction.QUIET -> {
                val stops = arrayOf(0f to 0.08f, -0.32f to 0.12f, 0.32f to 0.12f, 0f to 0.22f)
                val (gx, gy) = stops[lookIndex % stops.size]
                lookIndex++
                targetGazeX = gx
                targetGazeY = gy
                nextSaccadeAt = now + if (silentMode) 1700L else 1400L
            }
            Reaction.OFFLINE -> {
                targetGazeX = 0f
                targetGazeY = 0.28f
                nextSaccadeAt = now + 2200L
            }
            else -> {
                val stops = arrayOf(
                    0f to -0.06f,
                    -0.38f to 0.05f,
                    0.42f to 0.02f,
                    0.12f to -0.22f,
                    -0.18f to 0.18f,
                    0f to -0.04f
                )
                val (gx, gy) = stops[lookIndex % stops.size]
                lookIndex++
                targetGazeX = gx
                targetGazeY = gy
                nextSaccadeAt = now + 1250L + ((now % 4) * 180L)
            }
        }
    }

    private fun updateBlink(now: Long, dt: Float, current: Reaction) {
        if (current == Reaction.OFFLINE) {
            blinkProgress = (blinkProgress + dt * 3f).coerceAtMost(0.82f)
            return
        }
        if (blinkClosing) {
            blinkProgress += dt * 11f
            if (blinkProgress >= 1f) {
                blinkProgress = 1f
                blinkClosing = false
            }
        } else if (blinkProgress > 0f) {
            blinkProgress = (blinkProgress - dt * 8f).coerceAtLeast(0f)
        } else if (now >= nextBlinkAt) {
            blinkClosing = true
            nextBlinkAt = now + when (current) {
                Reaction.WORK, Reaction.STRAIN -> 2400L
                Reaction.QUIET -> 4200L
                else -> 3200L
            } + (now % 1400L)
        }
    }

    private fun accentFor(current: Reaction): Int = when {
        pushToTalk -> 0xFF34D399.toInt()          // Vivid emerald while holding to speak
        current == Reaction.OFFLINE -> 0xFF64748B.toInt()
        current == Reaction.ANGRY -> 0xFFFF5C6C.toInt()
        current == Reaction.CONFUSED -> 0xFFF59E0B.toInt()
        current == Reaction.STRAIN -> 0xFFFB923C.toInt()
        current == Reaction.WIN -> 0xFF34D399.toInt()
        current == Reaction.WORK -> 0xFF818CF8.toInt()
        current == Reaction.THINK -> 0xFF60A5FA.toInt()
        current == Reaction.TALK -> 0xFF38BDF8.toInt()
        current == Reaction.WAIT -> 0xFFFBBF24.toInt()
        silentMode -> 0xFFFBBF24.toInt()          // Calm amber ring in silent/subtitle mode
        muted -> 0xFF94A3B8.toInt()
        else -> blendColor(0xFF38BDF8.toInt(), moodAccent, 0.28f)
    }

    private fun blendColor(a: Int, b: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(a) * inv + Color.red(b) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(a) * inv + Color.green(b) * ratio).toInt().coerceIn(0, 255)
        val bl = (Color.blue(a) * inv + Color.blue(b) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, bl)
    }

    private fun ensureShaders(radius: Float) {
        val key = (radius * 10f).toInt()
        if (key == lastSize && bodyShader != null && glossShader != null) return
        lastSize = key
        bodyShader = RadialGradient(
            -radius * 0.22f, -radius * 0.30f, radius * 1.35f,
            intArrayOf(0xFF203354.toInt(), 0xFF0E172A.toInt(), 0xFF070C17.toInt()),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        glossShader = LinearGradient(
            0f, -radius, 0f, -radius * 0.05f,
            intArrayOf(0x46FFFFFF, 0x10FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrame).coerceIn(1L, 120L)) / 1000f
        lastFrame = now
        val elapsed = (now - since) / 1000f
        subtitleActive = silentMode && now < subtitlePulseUntil

        val current = when {
            pushToTalk -> Reaction.LISTEN
            workingSince != 0L && now - workingSince > 6500L -> Reaction.STRAIN
            mode == Reaction.WIN && elapsed > 4.5f -> if (muted) Reaction.QUIET else Reaction.LISTEN
            else -> mode
        }

        if (now >= nextSaccadeAt) pickNextGaze(current, now)
        val lerp = (dt * (if (current == Reaction.WORK || pushToTalk) 9.5f else 6.0f)).coerceAtMost(1f)
        gazeX += (targetGazeX - gazeX) * lerp
        gazeY += (targetGazeY - gazeY) * lerp
        updateBlink(now, dt, current)

        val t = (now % 600000L) / 1000f
        val accent = accentFor(current)
        val cx = w / 2f
        val cy = h / 2f
        val baseRadius = min(w, h) * 0.415f
        val breath = when {
            pushToTalk -> 1.045f + sin(t * 7.5f) * 0.025f
            current == Reaction.TALK || subtitleActive -> 1.015f + abs(sin(t * 9f)) * 0.025f
            current == Reaction.WORK -> 1.0f + sin(t * 4f) * 0.015f
            else -> 1.0f + sin(t * 2.1f) * 0.014f
        }
        val radius = baseRadius * breath
        ensureShaders(radius)

        canvas.save()
        canvas.translate(cx, cy + sin(t * 2.3f) * (baseRadius * 0.025f))

        // 1) Soft outer aura glow + expanding PTT / speaking ripple.
        paint.style = Paint.Style.FILL
        paint.color = (accent and 0x00FFFFFF) or (if (pushToTalk) 0x52000000 else 0x2E000000)
        canvas.drawCircle(0f, 0f, radius * (if (pushToTalk) 1.24f else 1.15f), paint)

        if (pushToTalk || current == Reaction.TALK || subtitleActive) {
            val ripple = (t * (if (pushToTalk) 1.9f else 1.3f)) % 1f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = baseRadius * 0.06f * (1f - ripple * 0.6f)
            val rippleAlpha = ((1f - ripple) * (if (pushToTalk) 185 else 115)).toInt()
            paint.color = (accent and 0x00FFFFFF) or (rippleAlpha shl 24)
            canvas.drawCircle(0f, 0f, radius * (1.03f + ripple * 0.24f), paint)
        }

        // 2) Glossy circular dark-glass face body.
        paint.style = Paint.Style.FILL
        paint.shader = bodyShader
        canvas.drawCircle(0f, 0f, radius, paint)
        paint.shader = null

        // Subtle inner iris-tinted ambient wash following gaze slightly.
        val washColor = (accent and 0x00FFFFFF) or (if (silentMode) 0x1E000000 else 0x26000000)
        paint.color = washColor
        canvas.drawCircle(gazeX * radius * 0.14f, gazeY * radius * 0.14f, radius * 0.72f, paint)

        // Subtle top glass reflection.
        paint.shader = glossShader
        canvas.drawCircle(0f, -radius * 0.12f, radius * 0.84f, paint)
        paint.shader = null

        // 3) Outer precision rim & scanning sweep arc.
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = baseRadius * 0.068f
        paint.color = (accent and 0x00FFFFFF) or 0x55000000
        canvas.drawCircle(0f, 0f, radius * 1.01f, paint)

        arcRect.set(-radius * 1.01f, -radius * 1.01f, radius * 1.01f, radius * 1.01f)
        when {
            pushToTalk -> {
                paint.color = accent
                val sweep = 110f + sin(t * 6f) * 28f
                canvas.drawArc(arcRect, t * 210f, sweep, false, paint)
                canvas.drawArc(arcRect, t * 210f + 180f, sweep * 0.7f, false, paint)
            }
            current == Reaction.WORK || current == Reaction.THINK -> {
                paint.color = accent
                paint.strokeWidth = baseRadius * 0.075f
                val sweep = if (current == Reaction.WORK) 96f else 68f
                val spin = t * (if (current == Reaction.WORK) 260f else 170f)
                canvas.drawArc(arcRect, spin, sweep, false, paint)
                paint.alpha = 110
                canvas.drawArc(arcRect, spin + 180f, sweep * 0.45f, false, paint)
                paint.alpha = 255
            }
            current == Reaction.TALK || subtitleActive -> {
                paint.color = accent
                val sweep = 75f + abs(sin(t * 8f)) * 55f
                canvas.drawArc(arcRect, 90f - sweep / 2f, sweep, false, paint)
                canvas.drawArc(arcRect, 270f - sweep / 2f, sweep * 0.6f, false, paint)
            }
            silentMode -> {
                paint.color = accent
                paint.strokeWidth = baseRadius * 0.06f
                canvas.drawArc(arcRect, 52f, 76f, false, paint)
            }
            else -> {
                paint.color = (accent and 0x00FFFFFF) or 0xCC000000.toInt()
                canvas.drawArc(arcRect, -135f, 80f, false, paint)
            }
        }

        // Subtle head tilt when inspecting or reacting.
        val headTilt = when {
            pushToTalk -> 0f
            current == Reaction.CONFUSED -> sin(t * 3.1f) * 9f
            current == Reaction.WORK -> gazeX * 5.5f
            current == Reaction.THINK -> -5f + gazeX * 4f
            current == Reaction.WAIT -> sin(t * 1.8f) * 6f
            current == Reaction.ANGRY -> sin(t * 22f) * 2.5f
            else -> gazeX * 3.2f
        }
        canvas.rotate(headTilt)

        // 4) Draw expressive moving eyes!
        val eyeOffsetX = radius * 0.34f
        val baseEyeY = -radius * 0.10f + gazeY * radius * 0.11f
        val eyeHalfW = radius * 0.19f
        val baseEyeHalfH = when {
            pushToTalk -> radius * 0.255f
            current == Reaction.WIN -> radius * 0.18f
            current == Reaction.ANGRY || current == Reaction.STRAIN -> radius * 0.145f
            silentMode && current == Reaction.QUIET -> radius * 0.165f
            else -> radius * 0.22f
        }
        val lidFactor = (1f - blinkProgress).coerceAtLeast(0.08f)
        val eyeHalfH = baseEyeHalfH * lidFactor
        val eyeColor = if (current == Reaction.OFFLINE) 0xFF94A3B8.toInt() else 0xFFEAF6FF.toInt()

        for (side in intArrayOf(-1, 1)) {
            val ex = side * eyeOffsetX + gazeX * radius * 0.13f
            val ey = baseEyeY

            // Soft blush cheeks on WIN / friendly state
            if (current == Reaction.WIN || (pushToTalk && side != 0)) {
                paint.style = Paint.Style.FILL
                paint.color = if (pushToTalk) 0x3334D399 else 0x44FB7185
                canvas.drawOval(
                    ex - eyeHalfW * 0.9f, ey + baseEyeHalfH * 1.05f,
                    ex + eyeHalfW * 0.9f, ey + baseEyeHalfH * 1.55f,
                    paint
                )
            }

            if (current == Reaction.WIN && blinkProgress < 0.5f) {
                // Happy smiling crescent eyes!
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = radius * 0.085f
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = eyeColor
                eyeRect.set(ex - eyeHalfW * 0.85f, ey - eyeHalfW * 0.35f, ex + eyeHalfW * 0.85f, ey + eyeHalfW * 0.75f)
                canvas.drawArc(eyeRect, 195f, 150f, false, paint)
            } else if (lidFactor <= 0.16f) {
                // Smooth closed blinking line.
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = radius * 0.07f
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = eyeColor
                canvas.drawLine(ex - eyeHalfW * 0.82f, ey + radius * 0.02f, ex + eyeHalfW * 0.82f, ey + radius * 0.02f, paint)
            } else {
                // Smooth glossy eye socket + iris + pupil + catchlights.
                paint.style = Paint.Style.FILL
                paint.color = eyeColor
                eyeRect.set(ex - eyeHalfW, ey - eyeHalfH, ex + eyeHalfW, ey + eyeHalfH)
                val corner = eyeHalfW.coerceAtMost(eyeHalfH)
                canvas.drawRoundRect(eyeRect, corner, corner, paint)

                // Tracked iris & pupil inside eye
                val pupilX = ex + gazeX * eyeHalfW * 0.40f
                val pupilY = ey + gazeY * eyeHalfH * 0.36f
                val irisR = min(eyeHalfW * 0.72f, eyeHalfH * 0.72f)
                paint.color = blendColor(accent, 0xFF0E172A.toInt(), 0.25f)
                canvas.drawCircle(pupilX, pupilY, irisR, paint)

                paint.color = 0xFF090F1D.toInt()
                canvas.drawCircle(pupilX, pupilY, irisR * 0.60f, paint)

                // Twin crisp catchlights for lifelike glassiness
                paint.color = Color.WHITE
                canvas.drawCircle(pupilX - irisR * 0.28f, pupilY - irisR * 0.28f, (irisR * 0.28f).coerceAtLeast(1.2f), paint)
                paint.alpha = 185
                canvas.drawCircle(pupilX + irisR * 0.26f, pupilY + irisR * 0.28f, (irisR * 0.14f).coerceAtLeast(0.8f), paint)
                paint.alpha = 255
            }

            // Expressive eyebrows
            if (current in setOf(Reaction.ANGRY, Reaction.STRAIN, Reaction.CONFUSED, Reaction.THINK, Reaction.WORK)) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = radius * 0.062f
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = (accent and 0x00FFFFFF) or 0xE6000000.toInt()
                val browY = ey - baseEyeHalfH - radius * 0.09f
                val innerLift = when (current) {
                    Reaction.ANGRY -> radius * 0.08f
                    Reaction.STRAIN -> -radius * 0.05f
                    Reaction.CONFUSED -> if (side == -1) -radius * 0.09f else radius * 0.04f
                    Reaction.THINK -> if (side == 1) -radius * 0.07f else radius * 0.02f
                    else -> radius * 0.03f
                }
                browPath.reset()
                browPath.moveTo(ex - side * eyeHalfW * 0.72f, browY + innerLift)
                browPath.quadTo(ex, browY - radius * 0.04f, ex + side * eyeHalfW * 0.78f, browY - innerLift * 0.5f)
                canvas.drawPath(browPath, paint)
            }
        }

        // 5) Expressive smooth mouth / silent subtitle wave.
        val mouthY = radius * 0.36f + gazeY * radius * 0.05f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = radius * 0.065f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = if (current == Reaction.OFFLINE) 0xFF94A3B8.toInt() else accent

        when {
            pushToTalk -> {
                // Subtle rhythmic voice bars while user is holding & speaking!
                paint.style = Paint.Style.FILL
                for (i in -2..2) {
                    val bx = i * radius * 0.12f
                    val bh = radius * (0.045f + abs(sin(t * 11f + i * 0.9f)) * 0.11f)
                    canvas.drawRoundRect(
                        bx - radius * 0.032f, mouthY - bh,
                        bx + radius * 0.032f, mouthY + bh,
                        radius * 0.03f, radius * 0.03f, paint
                    )
                }
            }
            current == Reaction.TALK || subtitleActive -> {
                paint.style = Paint.Style.FILL
                val openH = radius * (0.05f + abs(sin(t * 12f)) * 0.11f)
                val openW = radius * (0.19f + cos(t * 7f) * 0.03f)
                canvas.drawRoundRect(
                    -openW, mouthY - openH * 0.7f,
                    openW, mouthY + openH * 0.9f,
                    openH, openH, paint
                )
            }
            current == Reaction.WIN -> {
                mouthPath.reset()
                mouthPath.moveTo(-radius * 0.24f, mouthY - radius * 0.04f)
                mouthPath.quadTo(0f, mouthY + radius * 0.22f, radius * 0.24f, mouthY - radius * 0.04f)
                canvas.drawPath(mouthPath, paint)
            }
            current == Reaction.ANGRY || current == Reaction.STRAIN -> {
                mouthPath.reset()
                mouthPath.moveTo(-radius * 0.20f, mouthY + radius * 0.07f)
                mouthPath.quadTo(0f, mouthY - radius * 0.10f, radius * 0.20f, mouthY + radius * 0.07f)
                canvas.drawPath(mouthPath, paint)
            }
            current == Reaction.CONFUSED -> {
                mouthPath.reset()
                mouthPath.moveTo(-radius * 0.20f, mouthY + radius * 0.02f)
                mouthPath.quadTo(-radius * 0.06f, mouthY - radius * 0.08f, radius * 0.06f, mouthY + radius * 0.05f)
                mouthPath.quadTo(radius * 0.15f, mouthY + radius * 0.08f, radius * 0.22f, mouthY - radius * 0.02f)
                canvas.drawPath(mouthPath, paint)
            }
            current == Reaction.WORK || current == Reaction.THINK -> {
                // Focused tiny inspecting "o" / line mouth shifted slightly with gaze.
                val mx = gazeX * radius * 0.08f
                canvas.drawCircle(mx, mouthY, radius * 0.055f, paint)
            }
            current == Reaction.OFFLINE -> {
                canvas.drawLine(-radius * 0.14f, mouthY, radius * 0.14f, mouthY, paint)
            }
            silentMode -> {
                // Calm gentle quiet smile.
                mouthPath.reset()
                mouthPath.moveTo(-radius * 0.14f, mouthY)
                mouthPath.quadTo(0f, mouthY + radius * 0.07f, radius * 0.14f, mouthY)
                canvas.drawPath(mouthPath, paint)
            }
            else -> {
                mouthPath.reset()
                mouthPath.moveTo(-radius * 0.18f, mouthY - radius * 0.01f)
                mouthPath.quadTo(0f, mouthY + radius * 0.12f, radius * 0.18f, mouthY - radius * 0.01f)
                canvas.drawPath(mouthPath, paint)
            }
        }

        // Small crisp sweat bead only during STRAIN
        if (current == Reaction.STRAIN) {
            paint.style = Paint.Style.FILL
            paint.color = 0xFF38BDF8.toInt()
            val dropY = -radius * 0.45f + ((t * 0.8f) % 1f) * radius * 0.35f
            canvas.drawCircle(radius * 0.58f, dropY, radius * 0.075f, paint)
        }

        canvas.restore()

        // Smooth 30-45 fps animation during active states, gentler cadence when calm.
        val delay = when {
            pushToTalk || current == Reaction.WORK || current == Reaction.TALK || subtitleActive -> 28L
            current == Reaction.THINK || current == Reaction.CONFUSED -> 33L
            else -> 42L
        }
        postInvalidateDelayed(delay)
    }
}
