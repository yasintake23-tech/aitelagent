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
 * Cute pixel-art mascot floating inside a glossy circular glass halo.
 * Preserves the original personality moods (0..5) with chunky pixel hands,
 * smooth inspecting eye movement, and special pixel animations for every state
 * (magnifying glass when working, lightbulb when thinking, hearts/confetti on win,
 * steam puffs when angry, shush/subtitle bubble in silent mode, zZz when offline,
 * bouncy ear-cupping listener during push-to-talk).
 */
internal class LiveOrb(context: Context) : View(context) {
    private val mood = context.profile().getInt("tone", 0).coerceIn(0, 5)
    private val moodColor = colors[mood].toInt()
    private val speed = floatArrayOf(1.12f, 0.80f, 0.90f, 1.0f, 1.28f, 0.96f)[mood]
    private val amp = floatArrayOf(1.15f, 0.70f, 0.55f, 0.85f, 1.35f, 0.95f)[mood]

    private val ink = 0xFF151A2C.toInt()
    private val white = Color.WHITE
    private val sky = 0xFF38BDF8.toInt()
    private val emerald = 0xFF34D399.toInt()
    private val amber = 0xFFFBBF24.toInt()
    private val coral = 0xFFFF4D5A.toInt()
    private val pink = 0xFFFB7185.toInt()
    private val indigo = 0xFF818CF8.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val tmpRect = RectF()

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

    // Smooth inspecting gaze state (pixel pupils glide cleanly between stops).
    private var gazeX = 0f
    private var gazeY = 0f
    private var targetGazeX = 0f
    private var targetGazeY = 0f
    private var nextSaccadeAt = 0L
    private var lookIndex = 0

    // Natural smooth blink
    private var blinkProgress = 0f
    private var blinkClosing = false
    private var nextBlinkAt = SystemClock.uptimeMillis() + 2600L

    // Cached circular glass shaders
    private var bgShader: RadialGradient? = null
    private var lastShaderKey = 0
    private var compactDot = false

    fun setCompact(compact: Boolean) {
        if (compactDot == compact) return
        compactDot = compact
        invalidate()
    }

    fun react(state: LiveUiState) {
        val next = reaction(state)
        val now = SystemClock.uptimeMillis()
        muted = !state.mic
        silentMode = state.silentMode
        pushToTalk = state.pushToTalk
        val subLen = state.subtitle.length
        if (state.silentMode && subLen != lastSubtitleLen && state.subtitle.isNotBlank()) {
            subtitlePulseUntil = now + 1100L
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
            targetGazeY = -0.35f
            nextSaccadeAt = now + 500L
            return
        }
        val stops: Array<Pair<Float, Float>> = when (current) {
            Reaction.WORK -> arrayOf(
                -2.2f to 1.0f, 2.2f to 0.9f, -1.6f to 1.8f, 1.8f to 1.7f, 0f to 1.1f, -2.0f to -0.4f, 2.0f to -0.5f
            )
            Reaction.THINK -> arrayOf(
                -1.8f to -1.6f, 1.7f to -1.5f, 0.2f to -1.9f, -1.2f to -0.3f
            )
            Reaction.CONFUSED -> arrayOf(-2.0f to -0.4f, 2.1f to 0.5f, -1.4f to 0.9f)
            Reaction.WAIT -> arrayOf(-1.6f to -0.2f, 1.6f to -0.2f, 0f to -0.7f)
            Reaction.QUIET -> if (silentMode) arrayOf(0f to 0.2f, -1.2f to 0.3f, 1.2f to 0.3f, 0f to 0.6f)
            else arrayOf(-1.0f to 0.2f, 1.0f to 0.2f, 0f to 0.4f)
            Reaction.OFFLINE -> arrayOf(0f to 0.8f)
            else -> arrayOf(0f to -0.1f, -1.4f to 0.2f, 1.5f to 0.1f, 0.4f to -0.8f, -0.5f to 0.6f)
        }
        val (gx, gy) = stops[lookIndex % stops.size]
        lookIndex++
        targetGazeX = gx
        targetGazeY = gy
        nextSaccadeAt = now + when (current) {
            Reaction.WORK -> 680L
            Reaction.THINK -> 980L
            Reaction.CONFUSED -> 620L
            Reaction.QUIET -> 1600L
            else -> 1250L
        } + ((now % 4) * 110L)
    }

    private fun updateBlink(now: Long, dt: Float, current: Reaction) {
        if (current == Reaction.OFFLINE) {
            blinkProgress = (blinkProgress + dt * 3f).coerceAtMost(1f)
            return
        }
        if (blinkClosing) {
            blinkProgress += dt * 12f
            if (blinkProgress >= 1f) {
                blinkProgress = 1f
                blinkClosing = false
            }
        } else if (blinkProgress > 0f) {
            blinkProgress = (blinkProgress - dt * 9f).coerceAtLeast(0f)
        } else if (now >= nextBlinkAt) {
            blinkClosing = true
            nextBlinkAt = now + (if (current == Reaction.WORK) 2300L else 3300L) + (now % 1300L)
        }
    }

    private fun ringAccent(current: Reaction): Int = when {
        pushToTalk -> emerald
        current == Reaction.OFFLINE -> 0xFF64748B.toInt()
        current == Reaction.ANGRY -> coral
        current == Reaction.CONFUSED -> 0xFFF59E0B.toInt()
        current == Reaction.STRAIN -> 0xFFFB923C.toInt()
        current == Reaction.WIN -> emerald
        current == Reaction.WORK -> indigo
        current == Reaction.THINK -> 0xFF60A5FA.toInt()
        current == Reaction.TALK -> sky
        current == Reaction.WAIT -> amber
        silentMode -> amber
        muted -> 0xFF94A3B8.toInt()
        else -> sky
    }

    private fun ensureShader(radius: Float) {
        val key = (radius * 10f).toInt()
        if (key == lastShaderKey && bgShader != null) return
        lastShaderKey = key
        bgShader = RadialGradient(
            -radius * 0.2f, -radius * 0.25f, radius * 1.35f,
            intArrayOf(0xFF1D2C48.toInt(), 0xFF0E1628.toInt(), 0xFF070C17.toInt()),
            floatArrayOf(0f, 0.65f, 1f),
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
            mode == Reaction.WIN && elapsed > 4.8f -> if (muted) Reaction.QUIET else Reaction.LISTEN
            else -> mode
        }

        val t = (now % 600000L) / 1000f * speed
        val accent = ringAccent(current)
        val cx = w / 2f
        val cy = h / 2f
        val baseRadius = min(w, h) * 0.42f

        if (compactDot) {
            // Ultra-lightweight glowing pulsing dot while a task executes.
            val dotR = min(w, h) * (0.28f + sin(t * 4.2f) * 0.03f)
            paint.style = Paint.Style.FILL
            paint.color = (accent and 0x00FFFFFF) or 0x3D000000
            canvas.drawCircle(cx, cy, dotR * 1.52f, paint)
            paint.color = 0xEE0B1324.toInt()
            canvas.drawCircle(cx, cy, dotR * 1.15f, paint)
            paint.color = accent
            canvas.drawCircle(cx, cy, dotR * 0.62f, paint)
            // Cute tiny pixel highlight on dot core
            paint.color = 0xCCFFFFFF.toInt()
            canvas.drawCircle(cx - dotR * 0.2f, cy - dotR * 0.2f, dotR * 0.18f, paint)
            // Spinning mini arc around the dot
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = dotR * 0.22f
            paint.color = accent
            arcRect.set(cx - dotR * 1.18f, cy - dotR * 1.18f, cx + dotR * 1.18f, cy + dotR * 1.18f)
            canvas.drawArc(arcRect, t * 240f, 110f, false, paint)
            postInvalidateDelayed(65L)
            return
        }

        if (now >= nextSaccadeAt) pickNextGaze(current, now)
        val lerp = (dt * (if (current == Reaction.WORK || pushToTalk) 10f else 6.5f)).coerceAtMost(1f)
        gazeX += (targetGazeX - gazeX) * lerp
        gazeY += (targetGazeY - gazeY) * lerp
        updateBlink(now, dt, current)

        val breath = when {
            pushToTalk -> 1.045f + sin(t * 7.5f) * 0.024f
            current == Reaction.WIN -> 1.03f + abs(sin(t * 8f)) * 0.02f
            current == Reaction.TALK || subtitleActive -> 1.015f + abs(sin(t * 8.5f)) * 0.018f
            else -> 1.0f + sin(t * 2.2f) * 0.012f
        }
        val radius = baseRadius * breath
        ensureShader(radius)

        // 1) Circular translucent glass backdrop + outer halo ring (pairs with radial buttons).
        canvas.save()
        canvas.translate(cx, cy)

        paint.style = Paint.Style.FILL
        paint.color = (accent and 0x00FFFFFF) or (if (pushToTalk) 0x4E000000 else 0x2B000000)
        canvas.drawCircle(0f, 0f, radius * (if (pushToTalk) 1.22f else 1.14f), paint)

        if (pushToTalk || current == Reaction.TALK || subtitleActive) {
            val ripple = (t * (if (pushToTalk) 1.75f else 1.2f)) % 1f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = baseRadius * 0.055f * (1f - ripple * 0.6f)
            val alpha = ((1f - ripple) * (if (pushToTalk) 190 else 115)).toInt()
            paint.color = (accent and 0x00FFFFFF) or (alpha shl 24)
            canvas.drawCircle(0f, 0f, radius * (1.02f + ripple * 0.22f), paint)
        }

        paint.style = Paint.Style.FILL
        paint.shader = bgShader
        canvas.drawCircle(0f, 0f, radius, paint)
        paint.shader = null

        // Outer glass rim
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = baseRadius * 0.062f
        paint.color = (accent and 0x00FFFFFF) or 0x50000000
        canvas.drawCircle(0f, 0f, radius * 1.01f, paint)

        // Animated state arc on rim
        arcRect.set(-radius * 1.01f, -radius * 1.01f, radius * 1.01f, radius * 1.01f)
        paint.color = accent
        when {
            pushToTalk -> {
                val sweep = 105f + sin(t * 6f) * 26f
                canvas.drawArc(arcRect, t * 200f, sweep, false, paint)
                canvas.drawArc(arcRect, t * 200f + 180f, sweep * 0.65f, false, paint)
            }
            current == Reaction.WORK || current == Reaction.THINK -> {
                val sweep = if (current == Reaction.WORK) 92f else 66f
                val spin = t * (if (current == Reaction.WORK) 235f else 155f)
                canvas.drawArc(arcRect, spin, sweep, false, paint)
                paint.alpha = 110
                canvas.drawArc(arcRect, spin + 180f, sweep * 0.42f, false, paint)
                paint.alpha = 255
            }
            current == Reaction.WIN -> {
                canvas.drawArc(arcRect, t * 180f, 110f, false, paint)
                canvas.drawArc(arcRect, t * 180f + 180f, 110f, false, paint)
            }
            silentMode -> {
                canvas.drawArc(arcRect, 48f, 84f, false, paint)
            }
            else -> {
                paint.alpha = 190
                canvas.drawArc(arcRect, -135f, 75f, false, paint)
                paint.alpha = 255
            }
        }
        canvas.restore()

        // 2) Draw the adorable pixel-art character centered inside the circle!
        drawPixelMascot(canvas, cx, cy, radius * 2f, current, t, elapsed, accent)

        val delay = when {
            pushToTalk || current == Reaction.WORK || current == Reaction.TALK ||
                current == Reaction.WIN || current == Reaction.ANGRY || subtitleActive -> 38L
            current == Reaction.THINK || current == Reaction.CONFUSED -> 46L
            else -> 58L
        }
        postInvalidateDelayed(delay)
    }

    private fun drawPixelMascot(
        c: Canvas,
        cx: Float,
        cy: Float,
        diameter: Float,
        r: Reaction,
        t: Float,
        elapsed: Float,
        accent: Int
    ) {
        val wave = sin(t * 4.8f)
        val spin = cos(t * 4.8f)
        val cycle = (t * 1.15f) % 1f
        val frame = (elapsed * speed / (if (r == Reaction.WIN) 0.78f else 2.2f)).toInt() % 4
        val bob = sin(t * 3.1f) * amp * 0.85f

        paint.style = Paint.Style.FILL
        c.save()
        c.translate(cx, cy)
        // 48-unit virtual pixel coordinate grid mapped comfortably inside the circle.
        val unit = diameter / 49f
        c.scale(unit, unit)

        // Pixel helpers with crisp soft-rounded corners for maximum cuteness!
        fun px(x: Float, y: Float, w: Float, h: Float, color: Int = ink) {
            paint.color = color
            c.drawRoundRect(x, y, x + w, y + h, 0.85f, 0.85f, paint)
        }
        fun dot(x: Float, y: Float, rad: Float, color: Int = ink) {
            paint.color = color
            c.drawCircle(x, y, rad, paint)
        }
        fun sparkle(x: Float, y: Float, s: Float, color: Int = white) {
            px(x - s, y - 0.65f, s * 2f, 1.3f, color)
            px(x - 0.65f, y - s, 1.3f, s * 2f, color)
        }
        fun heart(x: Float, y: Float, s: Float, color: Int = pink) {
            px(x - 2f * s, y - s, 1.6f * s, 1.6f * s, color)
            px(x + 0.4f * s, y - s, 1.6f * s, 1.6f * s, color)
            px(x - 2f * s, y - 0.2f * s, 4f * s, 1.5f * s, color)
            px(x - 1.3f * s, y + 0.9f * s, 2.6f * s, 1.2f * s, color)
            px(x - 0.6f * s, y + 1.8f * s, 1.2f * s, 1.0f * s, color)
        }
        fun slash(x: Float, y: Float, angle: Float, len: Float, color: Int = ink) {
            c.save()
            c.rotate(angle, x, y)
            px(x - len / 2f, y - 0.8f, len, 1.6f, color)
            c.restore()
        }

        // Body posture & choreography
        var bodyY = bob + 0.5f
        var bodyX = 0f
        var tilt = bob * 1.4f + gazeX * 1.6f
        var scaleX = 1f
        var scaleY = 1f
        var leftHandX = -14.2f
        var rightHandX = 14.2f
        var leftHandY = 4.5f + sin(t * 5.2f) * amp
        var rightHandY = 4.5f + cos(t * 5.2f) * amp

        var eyeH = 4.6f
        var mouthH = 1.6f
        var smile = mood == 0 || mood >= 4
        var frown = false
        var surprise = false
        var wink = false
        var spiral = false
        var starEyes = false
        var brows = false
        var rosy = false
        var flush = false
        var eyesClosed = false

        when {
            pushToTalk -> {
                // Happy bouncy listener cupping both pixel hands up!
                val hop = abs(sin(t * 7.5f))
                bodyY = -hop * 2.1f
                scaleX = 1.04f - hop * 0.05f
                scaleY = 0.97f + hop * 0.07f
                tilt = sin(t * 4.5f) * 3.5f
                eyeH = 5.5f
                smile = true
                mouthH = 2.6f + hop * 1.3f
                rosy = true
                leftHandX = -14.5f
                rightHandX = 14.5f
                leftHandY = -2.0f - hop * 2.4f
                rightHandY = -2.0f - hop * 2.4f
            }
            r == Reaction.WIN -> {
                // Joyful victory bounce + raised pixel hands + star eyes!
                val jump = abs(sin(t * 8.2f))
                bodyY = -jump * 3.4f
                scaleX = 1.06f - jump * 0.08f
                scaleY = 0.94f + jump * 0.1f
                tilt = sin(t * 6.5f) * 8f
                starEyes = frame % 2 == 0
                wink = frame == 1
                smile = true
                rosy = true
                mouthH = 3.2f + jump * 1.2f
                leftHandX = -13.6f
                rightHandX = 13.6f
                leftHandY = -8.5f + sin(t * 10f) * 2.5f
                rightHandY = -8.5f - sin(t * 10f) * 2.5f
            }
            r == Reaction.WORK -> {
                // Focused inspecting sway!
                tilt = gazeX * 2.5f + sin(t * 3.5f) * 2.5f
                eyeH = 4.2f
                brows = frame == 2
                leftHandX = -14.5f
                leftHandY = 3.0f + sin(t * 5f) * 1.5f
                // Right hand holds the animated pixel magnifying glass (drawn below).
                val sweepX = sin(t * 3.4f) * 6.2f
                val sweepY = cos(t * 2.5f) * 3.4f + 3.0f
                rightHandX = 9.0f + sweepX * 0.45f
                rightHandY = 6.0f + sweepY * 0.4f
            }
            r == Reaction.THINK -> {
                tilt = -6f + sin(t * 2.2f) * 2.5f
                brows = true
                surprise = frame == 3
                mouthH = 1.5f
                leftHandX = -14.0f
                leftHandY = 5.0f
                // Chin-scratching thinking hand!
                rightHandX = 6.8f
                rightHandY = 7.8f + sin(t * 5f) * 1.1f
            }
            r == Reaction.TALK -> {
                val beat = abs(sin(t * 12f))
                mouthH = 2.0f + beat * 3.6f
                tilt = sin(t * 4.5f) * 4.5f
                bodyY = -beat * 1.2f
                rosy = frame == 2
                wink = frame == 2
                smile = true
                leftHandY = 2.0f + sin(t * 7f) * 3.5f
                rightHandY = 2.0f - sin(t * 7f) * 3.5f
            }
            r == Reaction.STRAIN -> {
                bodyX = sin(t * 22f) * 0.55f
                eyeH = 2.8f
                brows = true
                frown = true
                mouthH = 2.2f
                leftHandY = 1.5f + wave * 2.5f
                rightHandY = 1.5f - wave * 2.5f
            }
            r == Reaction.CONFUSED -> {
                spiral = frame == 0 || frame == 3
                tilt = 9f * sin(t * 2.9f)
                frown = frame == 2
                surprise = frame == 1
                leftHandX = -13.5f
                leftHandY = -2.5f + sin(t * 4f) * 2f
                rightHandY = 6.0f
            }
            r == Reaction.ANGRY -> {
                bodyX = sin(t * 32f) * 0.9f
                brows = true
                frown = true
                flush = true
                rosy = true
                eyeH = 3.1f
                mouthH = 2.6f
                leftHandY = -3.5f + wave * 2f
                rightHandY = -3.5f - wave * 2f
            }
            r == Reaction.WAIT -> {
                tilt = -6f + sin(t * 2.1f) * 3f
                brows = true
                surprise = frame == 0
                leftHandY = 3.5f + abs(sin(t * 5f)) * 2f
                rightHandY = 3.5f + abs(cos(t * 5f)) * 2f
            }
            r == Reaction.OFFLINE -> {
                bodyY = 1.8f + sin(t * 1.6f) * 0.8f
                eyesClosed = true
                mouthH = 1.1f
                smile = false
                tilt = -4f
                leftHandY = 7.2f
                rightHandY = 7.2f
            }
            r == Reaction.QUIET && silentMode -> {
                // Adorable calm shush pose in silent mode; gently mouths when subtitle arrives!
                bodyY = sin(t * 2.0f) * 0.7f
                tilt = sin(t * 1.5f) * 3f
                smile = true
                eyeH = 4.0f
                if (subtitleActive) {
                    mouthH = 1.8f + abs(sin(t * 11f)) * 2.1f
                    rightHandX = 13.8f
                    rightHandY = 2.5f + sin(t * 6f) * 2f
                } else {
                    // Cute pixel hand gently held over mouth ("şşş")
                    rightHandX = 2.8f
                    rightHandY = 3.2f + sin(t * 2.5f) * 0.6f
                }
                leftHandY = 6.2f + sin(t * 2.2f) * 0.6f
            }
            r == Reaction.QUIET -> {
                eyesClosed = frame == 0 || frame == 2
                mouthH = 1.3f
                tilt = sin(t * 1.8f) * 4f
                leftHandY = 6.5f
                rightHandY = 6.5f
            }
            else -> {
                // LISTEN: friendly curious bounce + occasional playful wave!
                if (frame == 3) {
                    rightHandY = -5.5f + sin(t * 10f) * 2.5f
                    rightHandX = 14.5f
                    wink = mood == 4
                    smile = true
                }
                eyeH = 4.8f + wave * 0.25f
                tilt = sin(t * 2.4f) * 3.2f + gazeX * 1.8f
            }
        }

        // Personality body motion overlays
        when (mood) {
            0 -> bodyY -= abs(wave) * 0.8f
            1 -> tilt -= 3.5f
            3 -> gazeX += sin(t * 2.6f) * 0.15f
            4 -> { scaleX *= 1f + wave * 0.03f; scaleY *= 1f - wave * 0.03f }
            5 -> tilt += 3.2f
        }

        c.translate(bodyX, bodyY)
        c.rotate(tilt * amp)
        c.scale(scaleX, scaleY)

        // Chunky rounded pixel body (classic adorable silhouette!)
        px(-11f, -11f, 22f, 22f, moodColor)
        px(-13f, -8f, 26f, 16f, moodColor)
        px(-8f, -13f, 16f, 26f, moodColor)
        // Soft glossy pixel highlight strips on top/left
        px(-7f, -11.6f, 11f, 1.5f, 0x66FFFFFF)
        px(-11.4f, -6.5f, 1.3f, 5f, 0x38FFFFFF)

        // Angry / blushing flush overlay
        if (flush) {
            px(-11f, -10.5f, 22f, 10.5f, 0x66FF2233)
        }

        // Nose bridge for glasses moods (3 & 5)
        if (mood == 3 || mood == 5) px(-2f, -3f, 4f, 1.6f, ink)

        // Eyes + mood accessories
        val blinkScale = (1f - blinkProgress).coerceAtLeast(0.14f)
        for (i in 0..1) {
            val side = if (i == 0) -1f else 1f
            val ex = side * 5.4f
            val ey = -2.1f + gazeY * 0.7f
            var pupil = ink

            when (mood) {
                0 -> dot(ex * 1.48f, 2.2f, 1.9f + 0.25f * wave, 0xFFFF9371.toInt())
                1 -> slash(ex, -6.6f, side * (16f + wave * 5f), 4.2f)
                2 -> slash(ex, -6.8f, -side * (6f + wave * 3f), 5.6f)
                3 -> {
                    px(ex - 4.4f, -6.4f, 8.8f, 7.8f, ink)
                    px(ex - 3.4f, -5.4f, 6.8f, 5.8f, 0xFFA8FFED.toInt())
                }
                4 -> sparkle(ex * 1.52f, 2.4f, 1.5f + 0.35f * wave, 0xFFFFD166.toInt())
                5 -> {
                    px(ex - 4.9f, -5.8f, 9.8f, 7.2f, ink)
                    pupil = white
                    slash(ex + 1.8f * spin, -4.6f, -30f, 2.2f, 0x99FFFFFF.toInt())
                }
            }
            if (brows) slash(ex, -7.8f, -side * (if (r == Reaction.ANGRY) 28f else 20f), 6.0f, ink)
            if (rosy) px(ex * 1.45f - 2.1f, 2.0f, 4.2f, 2.0f, if (r == Reaction.ANGRY) coral else 0xCCFF7A90.toInt())

            when {
                spiral -> {
                    for (j in 0..13) {
                        val a = j * 0.68f + t * 9.5f
                        dot(ex + cos(a) * j * 0.24f, -2.0f + sin(a) * j * 0.24f, 0.72f, pupil)
                    }
                }
                starEyes -> sparkle(ex, -2.0f, 2.9f + wave * 0.55f, if (mood == 5) white else 0xFFFFE066.toInt())
                eyesClosed || (wink && i == 1) || blinkScale <= 0.24f -> {
                    slash(ex, -2.0f, side * 5f, 5.2f, pupil)
                }
                r == Reaction.WIN && !wink -> {
                    // Cute happy ^ ^ pixel eyes
                    slash(ex - 1.3f, -2.2f, -35f, 3.2f, pupil)
                    slash(ex + 1.3f, -2.2f, 35f, 3.2f, pupil)
                }
                else -> {
                    val hCur = (eyeH * blinkScale).coerceAtLeast(1.4f)
                    val gx = ex + gazeX * 0.85f
                    val gy = ey
                    px(gx - 1.65f, gy - hCur / 2f, 3.3f, hCur, pupil)
                    // Tiny adorable white pixel catchlight!
                    if (hCur >= 2.6f) {
                        px(gx - 0.95f, gy - hCur / 2f + 0.5f, 1.25f, 1.25f, white)
                    }
                }
            }
        }

        // Cute expressive pixel mouth
        if (surprise) {
            dot(0f, 5.0f, 1.8f + mouthH * 0.22f, ink)
        } else {
            px(-3.2f, 4.0f, 6.4f, mouthH, ink)
            if (frown || smile) {
                for (s in intArrayOf(-1, 1)) {
                    px(s * 3.5f - 0.9f, if (frown) 5.0f else 3.0f, 1.8f, 1.9f, ink)
                }
            }
            if ((mood == 4 || r == Reaction.WIN) && mouthH > 2.4f) {
                px(-1.6f, 3.2f + mouthH, 3.2f, 1.5f, pink)
            }
        }

        // Tiny floating pixel hands (always super cute!)
        px(leftHandX - 2.6f, leftHandY - 2.3f, 5.2f, 4.8f, white)
        px(rightHandX - 2.6f, rightHandY - 2.3f, 5.2f, 4.8f, white)

        // ===== SPECIAL STATE PIXEL ANIMATIONS =====

        // 1) Push-to-talk: dancing emerald pixel voice bars on both sides + top sparkle!
        if (pushToTalk) {
            for (j in 0..2) {
                val hBar = 3.0f + abs(sin(t * 11f + j * 1.1f)) * 4.5f
                px(-19.5f + j * 1.9f, -hBar / 2f, 1.2f, hBar, emerald)
                px(16.0f + j * 1.9f, -hBar / 2f, 1.2f, hBar, emerald)
            }
            sparkle(0f, -17.5f, 2.2f + abs(sin(t * 7f)) * 0.8f, emerald)
        }

        // 2) TALK: rhythmic cyan pixel sound bars beside head!
        if (r == Reaction.TALK) {
            for (j in 0..2) {
                val hBar = 2.8f + abs(sin(t * 10.5f + j * 0.9f)) * 4.2f
                px(-19.2f + j * 1.9f, -1f - hBar / 2f, 1.2f, hBar, white)
                px(15.6f + j * 1.9f, -1f - hBar / 2f, 1.2f, hBar, white)
            }
        }

        // 3) WORK: animated pixel magnifying glass inspecting around the face!
        if (r == Reaction.WORK) {
            val mx = 9.0f + sin(t * 3.4f) * 6.2f * 0.45f
            val my = 2.5f + cos(t * 2.5f) * 3.4f * 0.4f
            // Handle
            slash(mx + 2.8f, my + 2.8f, 45f, 4.8f, amber)
            // Rim + glass lens
            dot(mx, my, 4.1f, white)
            dot(mx, my, 2.9f, 0x9938BDF8.toInt())
            // Lens shine pixel
            px(mx - 1.4f, my - 1.6f, 1.6f, 1.1f, white)
        }

        // 4) THINK: floating 3-dot pixel thought trail + glowing pixel spark/bulb!
        if (r == Reaction.THINK) {
            val lift = sin(t * 4.2f) * 0.9f
            dot(9.5f, -11.5f + lift * 0.4f, 1.3f, white)
            dot(12.2f, -14.8f + lift * 0.7f, 1.9f, white)
            sparkle(14.5f, -18.2f + lift, 2.6f + sin(t * 7f) * 0.5f, amber)
        }

        // 5) WIN: floating pixel hearts & colorful confetti!
        if (r == Reaction.WIN) {
            val rise = (cycle * 10f)
            heart(-14.5f, -9.5f - rise * 0.75f, 0.95f, pink)
            heart(14.5f, -7.5f - ((cycle + 0.45f) % 1f) * 9f, 0.85f, coral)
            val confColors = intArrayOf(amber, emerald, sky, pink, white)
            for (k in 0..4) {
                val cxp = -14f + k * 7f + sin(t * 5f + k) * 2f
                val cyp = -18f + ((t * 9f + k * 5f) % 16f)
                px(cxp, cyp, 1.9f, 1.9f, confColors[k])
            }
        }

        // 6) CONFUSED: bouncing pixel '?' mark above head!
        if (r == Reaction.CONFUSED) {
            val qy = -17.5f + sin(t * 6f) * 1.4f
            px(10f, qy - 2.5f, 4.2f, 1.4f, amber)
            px(12.8f, qy - 1.2f, 1.4f, 2.2f, amber)
            px(11.1f, qy + 0.6f, 2.5f, 1.4f, amber)
            px(11.1f, qy + 2.8f, 1.4f, 1.4f, amber)
        }

        // 7) ANGRY: twin pixel steam puffs + angry vein cross!
        if (r == Reaction.ANGRY) {
            val puff = cycle * 6f
            dot(-14f - puff * 0.4f, -12f - puff, 2.4f - cycle * 1.2f, white)
            dot(14f + puff * 0.4f, -12f - puff, 2.4f - cycle * 1.2f, white)
            sparkle(10.5f, -11.5f, 2.7f + wave * 0.6f, coral)
        }

        // 8) STRAIN: sliding blue pixel sweat drop!
        if (r == Reaction.STRAIN) {
            val sy = -10.5f + cycle * 13.5f
            dot(11.2f, sy, 2.1f, sky)
            dot(11.2f, sy - 1.5f, 1.2f, sky)
            dot(10.6f, sy - 0.5f, 0.65f, white)
        }

        // 9) WAIT: pulsing amber dots above head!
        if (r == Reaction.WAIT) {
            for (i in 0..2) {
                dot(i * 4.2f - 4.2f, -16.2f, 1.2f + 0.45f * sin(t * 6f - i * 1.2f), amber)
            }
        }

        // 10) SILENT MODE: floating pixel chat bubble with animated typing dots (· · ·)!
        if (silentMode && r == Reaction.QUIET && !pushToTalk) {
            val by = -16.2f + sin(t * 2.6f) * 0.8f
            val bx = 11.2f
            tmpRect.set(bx - 5.4f, by - 3.6f, bx + 5.4f, by + 2.8f)
            paint.color = white
            c.drawRoundRect(tmpRect, 1.8f, 1.8f, paint)
            // Tiny tail pixel
            px(bx - 3.2f, by + 2.2f, 2.2f, 2.0f, white)
            // Animated dots inside bubble
            val dotSpeed = if (subtitleActive) 10f else 4f
            for (i in 0..2) {
                val lift = if (subtitleActive) sin(t * dotSpeed - i * 1.1f) * 0.9f else 0f
                dot(bx - 2.6f + i * 2.6f, by - 0.4f + lift, if (subtitleActive) 1.0f else 0.85f, if (subtitleActive) amber else ink)
            }
        }

        // 11) OFFLINE: cute drifting pixel z Z z!
        if (r == Reaction.OFFLINE) {
            val zy = -13f - cycle * 6f
            val zx = 10f + sin(t * 2f) * 1.5f
            paint.color = 0xFFCBD5E1.toInt()
            // mini pixel Z
            px(zx, zy, 3.6f, 0.9f, 0xFFCBD5E1.toInt())
            slash(zx + 1.8f, zy + 1.8f, -45f, 3.8f, 0xFFCBD5E1.toInt())
            px(zx, zy + 2.7f, 3.6f, 0.9f, 0xFFCBD5E1.toInt())
        }

        // Subtle sparkle for friendly moods
        if (mood == 4 && r == Reaction.LISTEN && !pushToTalk) {
            sparkle(-12.5f, -12.5f, 2.0f + wave * 0.5f, amber)
        }

        c.restore()
    }
}
