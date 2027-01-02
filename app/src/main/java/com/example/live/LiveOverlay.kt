package com.example.live

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.service.AiDeviceAccessibilityService
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Session-only accessibility overlay: a glossy circular inspecting face ringed
 * by aesthetic radial buttons, with push-to-talk hold gestures and a frosted
 * subtitle pill for silent mode.
 */
internal class LiveOverlay(private val service: AiDeviceAccessibilityService) {
    companion object {
        private val bounds = Rect()
        fun blocks(x: Float, y: Float): Boolean = bounds.contains(x.toInt(), y.toInt())
    }

    private enum class IconKind { SILENT, TEXT, MIC, STOP, MINIMIZE }

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()
    private fun dpf(value: Float) = value * service.resources.displayMetrics.density

    private fun glassPill(fill: Int, stroke: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), stroke)
        cornerRadius = dpf(radiusDp.toFloat())
    }

    private class CircleIconButton(
        context: Context,
        private val kind: IconKind
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rect = RectF()
        private var fillColor = 0xDE0F192D.toInt()
        private var ringColor = 0x557AA8FF
        private var iconColor = 0xFFEAF3FF.toInt()
        private var activeFlag = false

        fun style(fill: Int, ring: Int, icon: Int, active: Boolean) {
            if (fillColor == fill && ringColor == ring && iconColor == icon && activeFlag == active) return
            fillColor = fill
            ringColor = ring
            iconColor = icon
            activeFlag = active
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) * 0.44f

            // Subtle glow halo when active
            if (activeFlag) {
                paint.style = Paint.Style.FILL
                paint.color = (ringColor and 0x00FFFFFF) or 0x33000000
                canvas.drawCircle(cx, cy, r * 1.13f, paint)
            }

            // Frosted circular body
            paint.style = Paint.Style.FILL
            paint.color = fillColor
            canvas.drawCircle(cx, cy, r, paint)

            // Crisp ring border
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.11f
            paint.color = ringColor
            canvas.drawCircle(cx, cy, r, paint)

            // Crisp vector icon
            paint.color = iconColor
            paint.strokeWidth = r * 0.145f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            val s = r * 0.46f
            when (kind) {
                IconKind.SILENT -> {
                    // Speaker body
                    path.reset()
                    path.moveTo(cx - s * 0.9f, cy - s * 0.35f)
                    path.lineTo(cx - s * 0.38f, cy - s * 0.35f)
                    path.lineTo(cx + s * 0.14f, cy - s * 0.82f)
                    path.lineTo(cx + s * 0.14f, cy + s * 0.82f)
                    path.lineTo(cx - s * 0.38f, cy + s * 0.35f)
                    path.lineTo(cx - s * 0.9f, cy + s * 0.35f)
                    path.close()
                    paint.style = Paint.Style.FILL
                    canvas.drawPath(path, paint)

                    paint.style = Paint.Style.STROKE
                    if (activeFlag) {
                        // Slashed sound wave = silent/subtitle mode active
                        canvas.drawLine(cx - s * 0.92f, cy - s * 0.92f, cx + s * 0.95f, cy + s * 0.92f, paint)
                    } else {
                        rect.set(cx - s * 0.12f, cy - s * 0.48f, cx + s * 0.68f, cy + s * 0.48f)
                        canvas.drawArc(rect, -52f, 104f, false, paint)
                        rect.set(cx - s * 0.25f, cy - s * 0.82f, cx + s * 1.02f, cy + s * 0.82f)
                        canvas.drawArc(rect, -48f, 96f, false, paint)
                    }
                }
                IconKind.TEXT -> {
                    // Crisp rounded chat bubble with two short text lines
                    paint.style = Paint.Style.STROKE
                    rect.set(cx - s * 0.92f, cy - s * 0.72f, cx + s * 0.92f, cy + s * 0.56f)
                    canvas.drawRoundRect(rect, s * 0.36f, s * 0.36f, paint)
                    // Small tail notch
                    canvas.drawLine(cx - s * 0.38f, cy + s * 0.56f, cx - s * 0.66f, cy + s * 0.94f, paint)
                    canvas.drawLine(cx - s * 0.66f, cy + s * 0.94f, cx - s * 0.04f, cy + s * 0.56f, paint)
                    // Writing lines inside
                    canvas.drawLine(cx - s * 0.48f, cy - s * 0.24f, cx + s * 0.48f, cy - s * 0.24f, paint)
                    canvas.drawLine(cx - s * 0.48f, cy + s * 0.14f, cx + s * 0.18f, cy + s * 0.14f, paint)
                }
                IconKind.MIC -> {
                    // Mic capsule
                    paint.style = Paint.Style.STROKE
                    rect.set(cx - s * 0.36f, cy - s * 0.86f, cx + s * 0.36f, cy + s * 0.18f)
                    canvas.drawRoundRect(rect, s * 0.36f, s * 0.36f, paint)
                    // Cradle arc
                    rect.set(cx - s * 0.68f, cy - s * 0.32f, cx + s * 0.68f, cy + s * 0.56f)
                    canvas.drawArc(rect, 0f, 180f, false, paint)
                    // Stand
                    canvas.drawLine(cx, cy + s * 0.56f, cx, cy + s * 0.94f, paint)
                    canvas.drawLine(cx - s * 0.36f, cy + s * 0.94f, cx + s * 0.36f, cy + s * 0.94f, paint)
                    if (!activeFlag) {
                        canvas.drawLine(cx - s * 0.84f, cy - s * 0.84f, cx + s * 0.84f, cy + s * 0.84f, paint)
                    }
                }
                IconKind.MINIMIZE -> {
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(cx - s * 0.82f, cy, cx + s * 0.82f, cy, paint)
                }
                IconKind.STOP -> {
                    paint.style = Paint.Style.STROKE
                    val k = s * 0.64f
                    canvas.drawLine(cx - k, cy - k, cx + k, cy + k, paint)
                    canvas.drawLine(cx + k, cy - k, cx - k, cy + k, paint)
                }
            }
        }
    }

    // Root container is completely transparent so only the face, radial buttons, and subtitle pill float.
    private val root = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }

    private val stageWidthPx = dp(152)
    private val stageHeightPx = dp(152)
    private val orbSizePx = dp(82)
    private val btnSizePx = dp(33)
    private val orbitRadiusPx = dpf(56f)

    private val orbStage = FrameLayout(service).apply {
        clipChildren = false
        clipToPadding = false
    }

    private val orb = LiveOrb(service)
    private val silentBtn = CircleIconButton(service, IconKind.SILENT).apply {
        contentDescription = "Sessiz mod: konuşmaz, altyazı ile yanıt verir"
    }
    private val textBtn = CircleIconButton(service, IconKind.TEXT).apply {
        contentDescription = "Yazılı görev gönder"
    }
    private val micBtn = CircleIconButton(service, IconKind.MIC).apply {
        contentDescription = "Mikrofonu aç veya kapat"
    }
    private val stopBtn = CircleIconButton(service, IconKind.STOP).apply {
        contentDescription = "Asistanı durdur"
    }

    private val minimizeBtn = CircleIconButton(service, IconKind.MINIMIZE).apply {
        contentDescription = "Paneli küçült"
    }

    // Compact camera preview card (shown only when camera watch is active).
    private val preview = object : android.widget.ImageView(service) {
        var marked = 0L
        var px = 0f
        var py = 0f
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF69FFDF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = dpf(2f)
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val age = SystemClock.uptimeMillis() - marked
            if (age !in 0L..2400L) return
            val pulse = (age % 800) / 800f
            pen.alpha = 255
            canvas.drawCircle(px, py, dpf(6f), pen)
            pen.alpha = ((1 - pulse) * 255).toInt()
            canvas.drawCircle(px, py, dpf(8f) + dpf(18f) * pulse, pen)
            postInvalidateOnAnimation()
        }
    }.apply {
        visibility = View.GONE
        alpha = 0.9f
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        background = glassPill(0xCC0A1724.toInt(), 0x4469FFDF, 14)
        clipToOutline = true
    }

    private fun textView(size: Float, color: Int = Color.WHITE) = TextView(service).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
    }

    private val vision = textView(10f, 0xFFBFDBFE.toInt()).apply {
        visibility = View.GONE
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    // Compact timer / task progress chip (shown only during active timed/planned tasks).
    private val badge = textView(11f, 0xFFBFDBFE.toInt()).apply {
        visibility = View.GONE
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = glassPill(0xD80B1324.toInt(), 0x4460A5FA, 14)
    }

    // Frosted subtitle bubble for silent mode, push-to-talk feedback, and approval prompts.
    private val subtitleTag = textView(10f, 0xFFFBBF24.toInt()).apply {
        visibility = View.GONE
        gravity = Gravity.START
    }
    private val subtitleText = textView(12.5f, 0xFFF1F5F9.toInt()).apply {
        gravity = Gravity.START
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.START
    }
    private val yes = textView(12f, 0xFF6EE7B7.toInt()).apply {
        text = "Onayla"
        background = glassPill(0x3334D399, 0x7734D399, 14)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    private val no = textView(12f, 0xFFFCA5A5.toInt()).apply {
        text = "Reddet"
        background = glassPill(0x33F87171, 0x77F87171, 14)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    private val approvalRow = LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
        setPadding(0, dp(6), 0, 0)
        addView(yes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        addView(no, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    private val subtitleCard = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = glassPill(0xE40B1324.toInt(), 0x555CAEFF, 18)
        addView(subtitleTag, LinearLayout.LayoutParams(-1, -2))
        addView(subtitleText, LinearLayout.LayoutParams(-1, -2))
        addView(approvalRow, LinearLayout.LayoutParams(-1, -2))
    }

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dp(10)
        y = dp(120)
    }

    private var shown = false
    private var composerShown = false
    private var composerBackdrop: FrameLayout? = null
    private var composerInput: EditText? = null
    private var buttonsOnLeft = false
    private var lastState = LiveUiState()
    private var hintText = ""
    private var hintUntil = 0L
    private val clearHintRunnable = Runnable {
        hintText = ""
        hintUntil = 0L
        renderSubtitle(lastState)
    }

    // Auto-shrink dot mode state
    private val dotStagePx = dp(44)
    private val dotOrbPx = dp(38)
    private var shrunk = false
    private var animatingShrink = false
    private var manuallyExpanded = false
    private var manuallyMinimized = false
    private val autoShrinkRunnable = Runnable {
        if (shown && !shrunk && !composerShown && !pttStarted && isTaskBusy(lastState)) {
            manuallyExpanded = false
            shrinkToDot(animate = true)
        }
    }

    // Touch / drag / press-and-hold state
    private var pttStarted = false
    private var holdRunnable: Runnable? = null

    init {
        val orbLp = FrameLayout.LayoutParams(orbSizePx, orbSizePx).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val btnLp = { FrameLayout.LayoutParams(btnSizePx, btnSizePx).apply { gravity = Gravity.TOP or Gravity.START } }
        orbStage.addView(orb, orbLp)
        orbStage.addView(silentBtn, btnLp())
        orbStage.addView(textBtn, btnLp())
        orbStage.addView(micBtn, btnLp())
        orbStage.addView(stopBtn, btnLp())
        orbStage.addView(minimizeBtn, btnLp())
        layoutArc(onLeft = false, animate = false)

        root.addView(orbStage, LinearLayout.LayoutParams(stageWidthPx, stageHeightPx))
        root.addView(preview, LinearLayout.LayoutParams(dp(96), dp(104)).apply { topMargin = dp(4) })
        root.addView(vision, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        root.addView(badge, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        root.addView(subtitleCard, LinearLayout.LayoutParams(dp(228), -2).apply { topMargin = dp(6) })

        yes.setOnClickListener { bounce(yes); GeminiLiveService.confirmAction(true) }
        no.setOnClickListener { bounce(no); GeminiLiveService.confirmAction(false) }
        silentBtn.setOnClickListener {
            silentBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            bounce(silentBtn)
            GeminiLiveService.toggleSilentMode()
            if (!lastState.silentMode) showHint("Sessiz mod • Konuşmak için yüze basılı tut", 3000L)
            else clearHint()
            resetAutoShrinkTimer()
        }
        textBtn.setOnClickListener {
            textBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            bounce(textBtn)
            if (composerShown) closeComposer() else openComposer()
            resetAutoShrinkTimer()
        }
        micBtn.setOnClickListener {
            micBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            bounce(micBtn)
            GeminiLiveService.toggleMicrophone()
            resetAutoShrinkTimer()
        }
        minimizeBtn.setOnClickListener {
            if (lastState.approval.isNotBlank() || pttStarted || composerShown) return@setOnClickListener
            minimizeBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            manuallyMinimized = true
            manuallyExpanded = false
            shrinkToDot(animate = true)
        }
        stopBtn.setOnClickListener {
            stopBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            bounce(stopBtn)
            GeminiLiveService.stopLive()
        }

        LiveFinger.origin = {
            val coords = IntArray(2)
            orb.getLocationOnScreen(coords)
            (coords[0] + orb.width * 0.5f) to (coords[1] + orb.height * 0.85f)
        }

        orb.contentDescription = "Dinlemek için dokun, basılı tutup konuş, taşımak için sürükle"
        var downX = 0f
        var downY = 0f
        var initialX = 0
        var initialY = 0
        var dragged = false
        val slop = ViewConfiguration.get(service).scaledTouchSlop

        orb.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    dragged = false
                    pttStarted = false
                    holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    val r = Runnable {
                        if (!dragged && shown) {
                            if (shrunk) expandFromDot(userTriggered = true, animate = true)
                            else resetAutoShrinkTimer()
                            pttStarted = true
                            orb.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            orb.animate().cancel()
                            orb.animate().scaleX(1.09f).scaleY(1.09f).setDuration(140)
                                .setInterpolator(OvershootInterpolator(1.6f)).start()
                            GeminiLiveService.pushToTalkBegin()
                        }
                    }
                    holdRunnable = r
                    mainHandler.postDelayed(r, 220L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pttStarted) return@setOnTouchListener true
                    if (!dragged && (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)) {
                        dragged = true
                        holdRunnable?.let { mainHandler.removeCallbacks(it) }
                        holdRunnable = null
                    }
                    if (!dragged) return@setOnTouchListener true
                    val dm = android.util.DisplayMetrics()
                    @Suppress("DEPRECATION")
                    wm.defaultDisplay.getRealMetrics(dm)
                    params.x = (initialX + event.rawX - downX).toInt()
                        .coerceIn(0, (dm.widthPixels - root.width).coerceAtLeast(0))
                    params.y = (initialY + event.rawY - downY).toInt()
                        .coerceIn(0, (dm.heightPixels - root.height).coerceAtLeast(0))
                    runCatching { wm.updateViewLayout(root, params) }
                    root.post { measureBounds() }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    holdRunnable = null
                    if (pttStarted) {
                        pttStarted = false
                        orb.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        orb.animate().cancel()
                        orb.animate().scaleX(1f).scaleY(1f).setDuration(200)
                            .setInterpolator(OvershootInterpolator(1.4f)).start()
                        GeminiLiveService.pushToTalkEnd()
                        resetAutoShrinkTimer()
                    } else if (dragged) {
                        val dm = android.util.DisplayMetrics()
                        @Suppress("DEPRECATION")
                        wm.defaultDisplay.getRealMetrics(dm)
                        val orbCenterOnScreen = params.x + root.width / 2f
                        val shouldFlipLeft = orbCenterOnScreen > dm.widthPixels * 0.55f
                        if (shouldFlipLeft != buttonsOnLeft) {
                            buttonsOnLeft = shouldFlipLeft
                            if (!shrunk) layoutArc(onLeft = shouldFlipLeft, animate = true)
                        }
                        if (!shrunk) resetAutoShrinkTimer()
                        root.post { measureBounds() }
                    } else if (shrunk) {
                        orb.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        expandFromDot(userTriggered = true, animate = true)
                    } else {
                        bounce(orb)
                        resetAutoShrinkTimer()
                        if (lastState.silentMode) {
                            showHint("Konuşmak için yüze basılı tut", 2600L)
                        } else {
                            GeminiLiveService.listenNow()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    holdRunnable = null
                    if (pttStarted) {
                        pttStarted = false
                        orb.animate().cancel()
                        orb.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
                        GeminiLiveService.pushToTalkEnd()
                        resetAutoShrinkTimer()
                    }
                    true
                }
                else -> false
            }
        }

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> measureBounds() }
    }

    /**
     * Positions the circular face orb and arranges the 4 aesthetic jewel buttons
     * smoothly along an outer arc hugging the face, auto-mirroring away from screen edges.
     */
    private fun layoutArc(onLeft: Boolean, animate: Boolean) {
        val orbCx = if (onLeft) stageWidthPx - orbSizePx * 0.54f else orbSizePx * 0.54f
        val orbCy = stageHeightPx * 0.5f
        val targetOrbX = orbCx - orbSizePx / 2f
        val targetOrbY = orbCy - orbSizePx / 2f

        val buttons = listOf(
            silentBtn to -78.0,
            textBtn to -39.0,
            minimizeBtn to 0.0,
            micBtn to 39.0,
            stopBtn to 78.0
        )

        fun moveView(v: View, tx: Float, ty: Float) {
            v.animate().cancel()
            if (animate) {
                v.animate().translationX(tx).translationY(ty).setDuration(240)
                    .setInterpolator(OvershootInterpolator(1.1f)).start()
            } else {
                v.translationX = tx
                v.translationY = ty
            }
        }

        moveView(orb, targetOrbX, targetOrbY)
        for ((btn, deg) in buttons) {
            val angleDeg = if (onLeft) 180.0 - deg else deg
            val rad = angleDeg * PI / 180.0
            val bx = orbCx + (cos(rad) * orbitRadiusPx).toFloat() - btnSizePx / 2f
            val by = orbCy + (sin(rad) * orbitRadiusPx).toFloat() - btnSizePx / 2f
            moveView(btn, bx, by)
        }
    }

    private fun styleTextButton() {
        if (composerShown) {
            textBtn.style(0xE60B2940.toInt(), 0xFF38BDF8.toInt(), 0xFFE0F2FE.toInt(), true)
        } else {
            textBtn.style(0xDE0F192D.toInt(), 0x557AA8FF, 0xFFE2E8F0.toInt(), false)
        }
    }

    private fun openComposer() {
        if (composerShown || !shown) return
        val dm = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        val cardWidth = (dm.widthPixels - dp(40)).coerceIn(dp(230), dp(304))

        val imm = service.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val backdrop = object : FrameLayout(service) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closeComposer()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(0x55050A14)
            setOnClickListener { closeComposer() }
        }

        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = glassPill(0xF20B1324.toInt(), 0x885CAEFF.toInt(), 20)
            isClickable = true
            isFocusable = true
        }

        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = textView(12.5f, 0xFF93C5FD.toInt()).apply {
            text = "Görev yaz"
            gravity = Gravity.START
            setTypeface(typeface, Typeface.BOLD)
        }
        val closeX = textView(14f, 0xFF94A3B8.toInt()).apply {
            text = "✕"
            contentDescription = "Kapat"
            setPadding(dp(10), dp(2), dp(4), dp(2))
            setOnClickListener { closeComposer() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeX, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val input = EditText(service).apply {
            hint = "Örn: YouTube'da müzik aç"
            setHintTextColor(0x8894A3B8.toInt())
            setTextColor(Color.WHITE)
            textSize = 14f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = glassPill(0xFF141F35.toInt(), 0x5560A5FA, 14)
        }

        val footer = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val note = textView(10.5f, 0xFFFBBF24.toInt()).apply {
            gravity = Gravity.START
            text = if (lastState.control) "" else "Kontrol kapalı • yanıt verir"
            visibility = if (lastState.control) View.INVISIBLE else View.VISIBLE
        }
        val sendBtn = textView(12.5f, 0xFFFFFFFF.toInt()).apply {
            text = "Gönder"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            background = glassPill(0xFF0EA5E9.toInt(), 0x997DD3FC.toInt(), 16)
        }

        fun submit() {
            val task = input.text?.toString()?.trim().orEmpty()
            if (task.isBlank()) {
                bounce(card)
                return
            }
            sendBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            runCatching { imm.hideSoftInputFromWindow(input.windowToken, 0) }
            closeComposer()
            bounce(orb)
            GeminiLiveService.sendText(task)
            if (lastState.silentMode) showHint("Görev gönderildi", 1800L)
        }

        input.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEND ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                submit()
                true
            } else {
                false
            }
        }
        sendBtn.setOnClickListener { submit() }

        footer.addView(note, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        footer.addView(sendBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        card.addView(header, LinearLayout.LayoutParams(-1, -2))
        card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        card.addView(footer, LinearLayout.LayoutParams(-1, -2))

        val cardLp = FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(24)
        }
        backdrop.addView(card, cardLp)

        val composerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        if (runCatching { wm.addView(backdrop, composerParams) }.isFailure) return
        composerBackdrop = backdrop
        composerInput = input
        composerShown = true
        styleTextButton()

        // Smooth pop-in animation and immediate keyboard focus
        card.scaleX = 0.90f
        card.scaleY = 0.90f
        card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180)
            .setInterpolator(OvershootInterpolator(1.2f)).start()

        input.postDelayed({
            if (composerShown && input.isAttachedToWindow) {
                input.requestFocus()
                runCatching { imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
            }
        }, 60L)
    }

    private fun closeComposer() {
        val backdrop = composerBackdrop
        val input = composerInput
        composerBackdrop = null
        composerInput = null
        composerShown = false
        styleTextButton()
        if (input != null) {
            val imm = service.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            runCatching { imm.hideSoftInputFromWindow(input.windowToken, 0) }
        }
        if (backdrop != null) {
            runCatching { wm.removeViewImmediate(backdrop) }
        }
        resetAutoShrinkTimer()
    }

    private fun isTaskBusy(state: LiveUiState): Boolean =
        state.approval.isBlank() && !state.pushToTalk && (
            state.phase == "Uyguluyor" ||
                state.phase == "Analiz" ||
                (state.phase == "Düşünüyor" && (state.taskStep.isNotBlank() || state.planProgress.isNotBlank()))
            )

    private fun resetAutoShrinkTimer() {
        mainHandler.removeCallbacks(autoShrinkRunnable)
        if (shown && !shrunk && manuallyExpanded && !composerShown && !pttStarted && isTaskBusy(lastState)) {
            mainHandler.postDelayed(autoShrinkRunnable, 5000L)
        }
    }

    /**
     * Smoothly spirals the 4 radial buttons into the orb and spins/shrinks the face
     * into a tiny lightweight glowing dot so the underlying app stays wide open.
     */
    private fun shrinkToDot(animate: Boolean) {
        if (shrunk || !shown) return
        mainHandler.removeCallbacks(autoShrinkRunnable)
        shrunk = true
        animatingShrink = true

        subtitleCard.visibility = View.GONE
        preview.visibility = View.GONE
        vision.visibility = View.GONE
        renderBadge(lastState)

        val orbCx = if (buttonsOnLeft) stageWidthPx - orbSizePx * 0.54f else orbSizePx * 0.54f
        val orbCy = stageHeightPx * 0.5f
        val buttons = listOf(silentBtn, textBtn, minimizeBtn, micBtn, stopBtn)

        fun finishShrink() {
            for (b in buttons) {
                b.animate().cancel()
                b.visibility = View.GONE
                b.alpha = 1f
                b.scaleX = 1f
                b.scaleY = 1f
                b.rotation = 0f
            }
            orb.animate().cancel()
            orb.rotation = 0f
            orb.scaleX = 1f
            orb.scaleY = 1f
            orb.setCompact(true)

            val stageLp = orbStage.layoutParams
            stageLp.width = dotStagePx
            stageLp.height = dotStagePx
            orbStage.layoutParams = stageLp

            val orbLp = orb.layoutParams
            orbLp.width = dotOrbPx
            orbLp.height = dotOrbPx
            orb.layoutParams = orbLp
            orb.translationX = (dotStagePx - dotOrbPx) / 2f
            orb.translationY = (dotStagePx - dotOrbPx) / 2f

            if (shown) runCatching { wm.updateViewLayout(root, params) }
            if (animate) {
                orb.scaleX = 0.65f
                orb.scaleY = 0.65f
                orb.animate().scaleX(1f).scaleY(1f).setDuration(180)
                    .setInterpolator(OvershootInterpolator(1.5f)).start()
            }
            animatingShrink = false
            if (shown && lastState.approval.isNotBlank()) expandFromDot(userTriggered = false, animate = false)
            else if (shown && !manuallyMinimized && !isTaskBusy(lastState)) expandFromDot(userTriggered = false, animate = false)
            root.post { measureBounds() }
        }

        if (!animate) {
            finishShrink()
            return
        }

        // Spiral all 4 radial buttons inward toward the spinning orb center.
        buttons.forEachIndexed { idx, b ->
            b.animate().cancel()
            b.animate()
                .translationX(orbCx - btnSizePx / 2f)
                .translationY(orbCy - btnSizePx / 2f)
                .scaleX(0.15f)
                .scaleY(0.15f)
                .rotation(180f)
                .alpha(0f)
                .setStartDelay(idx * 20L)
                .setDuration(240L)
                .setInterpolator(AccelerateInterpolator(1.2f))
                .start()
        }

        orb.animate().cancel()
        orb.animate()
            .rotationBy(360f)
            .scaleX(0.36f)
            .scaleY(0.36f)
            .setDuration(300L)
            .setInterpolator(AccelerateInterpolator(1.1f))
            .withEndAction {
                if (shrunk && shown) finishShrink()
                else animatingShrink = false
            }
            .start()
    }

    /**
     * Spins the tiny glowing dot back open into the full adorable pixel mascot
     * and gracefully fans the 4 radial buttons back around its perimeter arc.
     */
    private fun expandFromDot(userTriggered: Boolean, animate: Boolean) {
        if (!shrunk || !shown) return
        mainHandler.removeCallbacks(autoShrinkRunnable)
        shrunk = false
        animatingShrink = true
        if (userTriggered) manuallyMinimized = false
        manuallyExpanded = userTriggered && isTaskBusy(lastState)

        val stageLp = orbStage.layoutParams
        stageLp.width = stageWidthPx
        stageLp.height = stageHeightPx
        orbStage.layoutParams = stageLp

        val orbLp = orb.layoutParams
        orbLp.width = orbSizePx
        orbLp.height = orbSizePx
        orb.layoutParams = orbLp
        orb.setCompact(false)

        val buttons = listOf(silentBtn, textBtn, minimizeBtn, micBtn, stopBtn)
        for (b in buttons) {
            b.animate().cancel()
            b.visibility = View.VISIBLE
        }
        layoutArc(onLeft = buttonsOnLeft, animate = false)

        if (shown) runCatching { wm.updateViewLayout(root, params) }

        if (animate) {
            orb.animate().cancel()
            orb.rotation = -360f
            orb.scaleX = 0.36f
            orb.scaleY = 0.36f
            orb.animate()
                .rotation(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(340L)
                .setInterpolator(OvershootInterpolator(1.25f))
                .withEndAction {
                    animatingShrink = false
                    root.post { measureBounds() }
                }
                .start()

            buttons.forEachIndexed { idx, b ->
                b.scaleX = 0.2f
                b.scaleY = 0.2f
                b.alpha = 0f
                b.rotation = -160f
                b.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .rotation(0f)
                    .setStartDelay(idx * 35L)
                    .setDuration(260L)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .start()
            }
        } else {
            orb.rotation = 0f
            orb.scaleX = 1f
            orb.scaleY = 1f
            for (b in buttons) {
                b.scaleX = 1f; b.scaleY = 1f; b.alpha = 1f; b.rotation = 0f
            }
            animatingShrink = false
            root.post { measureBounds() }
        }

        renderSubtitle(lastState)
        renderBadge(lastState)
        preview.visibility = if (preview.drawable != null) View.VISIBLE else View.GONE
        vision.visibility = if (vision.text.isNotBlank()) View.VISIBLE else View.GONE
        if (manuallyExpanded) resetAutoShrinkTimer()
    }

    private fun showHint(text: String, durationMs: Long) {
        hintText = text
        hintUntil = SystemClock.elapsedRealtime() + durationMs
        mainHandler.removeCallbacks(clearHintRunnable)
        mainHandler.postDelayed(clearHintRunnable, durationMs)
        renderSubtitle(lastState)
    }

    private fun clearHint() {
        mainHandler.removeCallbacks(clearHintRunnable)
        hintText = ""
        hintUntil = 0L
        renderSubtitle(lastState)
    }

    fun cameraError(reason: String) {
        preview.setImageDrawable(null)
        preview.visibility = View.GONE
        vision.text = reason
        vision.visibility = if (shrunk) View.GONE else View.VISIBLE
    }

    fun preview(frame: Bitmap, caption: String) {
        preview.visibility = if (shrunk) View.GONE else View.VISIBLE
        preview.setImageBitmap(frame)
        vision.visibility = if (shrunk) View.GONE else View.VISIBLE
        if (vision.text.toString() != caption) vision.text = caption
    }

    fun mark(x: Double, y: Double) {
        val d = preview.drawable ?: return
        val point = floatArrayOf((x * d.intrinsicWidth / 1000).toFloat(), (y * d.intrinsicHeight / 1000).toFloat())
        preview.imageMatrix.mapPoints(point)
        preview.px = point[0]
        preview.py = point[1]
        preview.marked = SystemClock.uptimeMillis()
        preview.invalidate()
    }

    private fun bounce(view: View) {
        view.animate().cancel()
        view.scaleX = 0.84f
        view.scaleY = 0.84f
        view.animate().scaleX(1f).scaleY(1f).setDuration(300)
            .setInterpolator(OvershootInterpolator(2f)).start()
    }

    private fun measureBounds() {
        if (!shown || !root.isAttachedToWindow) return
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        bounds.set(location[0], location[1], location[0] + root.width, location[1] + root.height)
    }

    private fun setTextIfChanged(view: TextView, text: String) {
        if (view.text.toString() != text) view.text = text
    }

    private fun renderSubtitle(state: LiveUiState) {
        if (shrunk && state.approval.isBlank()) {
            subtitleCard.visibility = View.GONE
            return
        }
        val now = SystemClock.elapsedRealtime()
        val hasHint = hintText.isNotBlank() && now < hintUntil
        val hasApproval = state.approval.isNotBlank()
        val assistantSub = state.subtitle.trim().ifBlank {
            if (state.silentMode) state.assistantText.trim().takeLast(240) else ""
        }

        val borderColor: Int
        val tag: String
        val tagColor: Int
        val body: String

        when {
            hasApproval -> {
                borderColor = 0xAA34D399.toInt()
                tag = "Onaylıyor musunuz?"
                tagColor = 0xFF6EE7B7.toInt()
                body = state.approval
            }
            state.pushToTalk -> {
                borderColor = 0xCC34D399.toInt()
                tag = "Dinliyorum • bırakınca gönderilir"
                tagColor = 0xFF6EE7B7.toInt()
                body = state.userText.trim().ifBlank { "Konuşabilirsin…" }
            }
            state.silentMode && assistantSub.isNotBlank() -> {
                borderColor = 0x99FBBF24.toInt()
                tag = "Sessiz • Altyazı"
                tagColor = 0xFFFBBF24.toInt()
                body = assistantSub
            }
            hasHint -> {
                borderColor = 0x88FBBF24.toInt()
                tag = ""
                tagColor = 0xFFFBBF24.toInt()
                body = hintText
            }
            state.silentMode && state.userText.isNotBlank() && (state.phase == "Düşünüyor" || state.phase == "Uyguluyor") -> {
                borderColor = 0x8860A5FA.toInt()
                tag = "Düşünüyor…"
                tagColor = 0xFF93C5FD.toInt()
                body = state.userText.trim().takeLast(140)
            }
            state.status.contains("ses tanıma kullanılamıyor") -> {
                borderColor = 0x88F87171.toInt()
                tag = ""
                tagColor = 0xFFFCA5A5.toInt()
                body = "Ses tanıma yok"
            }
            else -> {
                subtitleCard.visibility = View.GONE
                return
            }
        }

        subtitleCard.background = glassPill(0xE40B1324.toInt(), borderColor, 18)
        subtitleTag.visibility = if (tag.isNotBlank()) View.VISIBLE else View.GONE
        if (tag.isNotBlank()) {
            subtitleTag.setTextColor(tagColor)
            setTextIfChanged(subtitleTag, tag)
        }
        setTextIfChanged(subtitleText, body)
        approvalRow.visibility = if (hasApproval) View.VISIBLE else View.GONE
        yes.isEnabled = state.phase != "Uyguluyor"
        no.isEnabled = yes.isEnabled
        subtitleCard.visibility = View.VISIBLE
    }

    fun show() {
        if (shown) return
        wm.addView(root, params)
        shown = true
        root.post { measureBounds() }
    }

    private fun renderBadge(state: LiveUiState) {
        val parts = buildList {
            if (state.remaining > 0) add("%02d:%02d".format(state.remaining / 60, state.remaining % 60))
            if (!shrunk) {
                if (state.planProgress.isNotBlank()) add(state.planProgress)
                if (state.taskStep.isNotBlank()) add(state.taskStep)
            }
        }
        if (parts.isNotEmpty()) {
            setTextIfChanged(badge, parts.joinToString(" • "))
            badge.visibility = View.VISIBLE
        } else badge.visibility = View.GONE
    }

    fun update(state: LiveUiState) {
        lastState = state
        orb.react(state)

        // Style the 4 radial glass jewel buttons to reflect live state.
        if (state.silentMode) {
            silentBtn.style(0xE62E2311.toInt(), 0xFFFBBF24.toInt(), 0xFFFDE68A.toInt(), true)
        } else {
            silentBtn.style(0xDE0F192D.toInt(), 0x557AA8FF, 0xFFE2E8F0.toInt(), false)
        }

        styleTextButton()

        if (state.pushToTalk) {
            micBtn.style(0xE60B2F26.toInt(), 0xFF34D399.toInt(), 0xFF6EE7B7.toInt(), true)
        } else if (state.mic) {
            micBtn.style(0xDE0D2234.toInt(), 0xFF38BDF8.toInt(), 0xFFBAE6FD.toInt(), true)
        } else {
            micBtn.style(0xDE161B2A.toInt(), 0x5594A3B8, 0xFF94A3B8.toInt(), false)
        }

        stopBtn.style(0xDE221319.toInt(), 0x99F87171.toInt(), 0xFFFCA5A5.toInt(), false)

        renderBadge(state)

        // Auto-shrink into a tiny glowing dot while executing a task; spin back open when done.
        val busy = isTaskBusy(state)
        if (busy) {
            if (!shrunk && !animatingShrink && !manuallyExpanded && !composerShown && !pttStarted) {
                shrinkToDot(animate = true)
            }
        } else {
            mainHandler.removeCallbacks(autoShrinkRunnable)
            manuallyExpanded = false
            if (manuallyMinimized && !shrunk && !animatingShrink && state.approval.isBlank() && !state.pushToTalk && !composerShown) {
                shrinkToDot(animate = true)
            }
            if (shrunk && !animatingShrink && (!manuallyMinimized || state.approval.isNotBlank() || state.pushToTalk)) {
                expandFromDot(userTriggered = false, animate = true)
            }
        }

        renderSubtitle(state)
    }

    fun close() {
        holdRunnable?.let { mainHandler.removeCallbacks(it) }
        holdRunnable = null
        mainHandler.removeCallbacks(clearHintRunnable)
        mainHandler.removeCallbacks(autoShrinkRunnable)
        pttStarted = false
        shrunk = false
        animatingShrink = false
        manuallyExpanded = false
        manuallyMinimized = false
        closeComposer()
        if (shown) runCatching { wm.removeViewImmediate(root) }
        shown = false
        LiveFinger.origin = null
        bounds.setEmpty()
        LiveFinger.close()
    }
}
