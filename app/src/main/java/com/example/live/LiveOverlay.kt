package com.example.live

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.service.AiDeviceAccessibilityService

/** Session-only accessibility overlay: no additional system overlay permission. */
internal class LiveOverlay(private val service: AiDeviceAccessibilityService) {
    companion object {
        private val bounds = Rect()
        fun blocks(x: Float, y: Float): Boolean = bounds.contains(x.toInt(), y.toInt())
    }
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()
    private fun bg(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); setStroke(dp(1), 0x335F9FFD); cornerRadius = dp(radius).toFloat()
    }
    private val panel = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = bg(0x99182033.toInt(), 26)
    }
    private fun label(value: String, size: Float) = TextView(service).apply {
        text = value; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(4), dp(6), dp(4), dp(6))
    }
    private val orb = LiveOrb(service)
    private val preview=object:android.widget.ImageView(service) {
        var marked=0L
        var px=0f
        var py=0f
        val pen=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color=0xFF69FFDF.toInt(); style=android.graphics.Paint.Style.STROKE; strokeWidth=dp(2).toFloat()
        }
        override fun onDraw(canvas:android.graphics.Canvas) {
            super.onDraw(canvas)
            val age=android.os.SystemClock.uptimeMillis()-marked
            if(age !in 0L..2400L) return
            val pulse=(age%800)/800f
            pen.alpha=255
            canvas.drawCircle(px,py,dp(6).toFloat(),pen)
            pen.alpha=((1-pulse)*255).toInt()
            canvas.drawCircle(px,py,dp(8)+dp(18)*pulse,pen)
            postInvalidateOnAnimation()
        }
    }.apply { visibility=View.GONE; alpha=.87f; scaleType=android.widget.ImageView.ScaleType.FIT_CENTER
        background=bg(0xAA0A1724.toInt(),14); clipToOutline=true }
    private val vision=label("",10f).apply { visibility=View.GONE }
    fun cameraError(reason:String) {
        preview.setImageDrawable(null)
        preview.visibility=View.GONE
        vision.text=reason
        vision.visibility=View.VISIBLE
    }
    fun preview(frame:android.graphics.Bitmap,caption:String) {
        preview.visibility=View.VISIBLE
        preview.setImageBitmap(frame)
        vision.visibility=View.VISIBLE
        if(vision.text!=caption) vision.text=caption
    }
    fun mark(x:Double,y:Double) {
        val d=preview.drawable ?: return
        val point=floatArrayOf((x*d.intrinsicWidth/1000).toFloat(),(y*d.intrinsicHeight/1000).toFloat())
        preview.imageMatrix.mapPoints(point)
        preview.px=point[0]; preview.py=point[1]
        preview.marked=android.os.SystemClock.uptimeMillis()
        preview.invalidate()
    }
    private val status = label("Bağlanıyor", 10f).apply { maxLines = 3 }
    private val timer = label("", 14f).apply { visibility = View.GONE; setTextColor(0xFFB7D8FF.toInt()) }
    private val step = label("", 10f).apply { maxLines = 2; visibility = View.GONE }
    private val mic = label("Mik", 11f)
    private val sound = label("Ses", 11f)
    private val approvalText = label("", 11f).apply { visibility = View.GONE }
    private val yes = label("Onayla", 12f).apply { setTextColor(0xFF8AF0AD.toInt()) }
    private val no = label("Reddet", 12f).apply { setTextColor(0xFFFFADAE.toInt()) }
    private val approvalRow = LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
        addView(yes, LinearLayout.LayoutParams(0, dp(44), 1f))
        addView(no, LinearLayout.LayoutParams(0, dp(44), 1f))
    }
    private val listen = label("Beni dinle", 11f).apply { setTextColor(0xFFB7D8FF.toInt()); background = bg(0x335F9FFD, 14) }
    private val stop = label("Durdur", 11f).apply { setTextColor(0xFFFFADAE.toInt()) }
    private val params = WindowManager.LayoutParams(
        dp(112), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(100) }
    private var shown = false
    init {
        panel.addView(orb, LinearLayout.LayoutParams(dp(60), dp(60)))
        panel.addView(preview,LinearLayout.LayoutParams(dp(96),dp(108)))
        panel.addView(vision)
        panel.addView(status)
        panel.addView(timer)
        panel.addView(step)
        panel.addView(LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(mic, LinearLayout.LayoutParams(0, dp(40), 1f))
            addView(sound, LinearLayout.LayoutParams(0, dp(40), 1f))
        })
        panel.addView(approvalText, LinearLayout.LayoutParams(-1, -2))
        panel.addView(approvalRow, LinearLayout.LayoutParams(-1, -2))
        panel.addView(listen, LinearLayout.LayoutParams(-1, dp(36)))
        panel.addView(stop, LinearLayout.LayoutParams(-1, dp(36)))
        yes.setOnClickListener { GeminiLiveService.confirmAction(true) }
        no.setOnClickListener { GeminiLiveService.confirmAction(false) }
        mic.setOnClickListener { bounce(mic); GeminiLiveService.toggleMicrophone() }
        sound.setOnClickListener { bounce(sound); GeminiLiveService.toggleSpeaker() }
        listen.setOnClickListener { bounce(listen); GeminiLiveService.listenNow() }
        stop.setOnClickListener { GeminiLiveService.stopLive() }
        var x = 0f; var y = 0f; var initialX = 0; var initialY = 0
        var dragged = false
        val slop = android.view.ViewConfiguration.get(service).scaledTouchSlop
        LiveFinger.origin = {
            val coords = IntArray(2)
            orb.getLocationOnScreen(coords)
            (coords[0]+orb.width*.8f) to (coords[1]+orb.height*.75f)
        }
        orb.contentDescription = "Dinlemek için dokun, taşımak için sürükle"
        orb.setOnClickListener { bounce(orb); GeminiLiveService.listenNow() }
        orb.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x = event.rawX; y = event.rawY; initialX = params.x; initialY = params.y; dragged = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragged && (kotlin.math.abs(event.rawX - x) > slop || kotlin.math.abs(event.rawY - y) > slop)) dragged = true
                    if (!dragged) return@setOnTouchListener true
                    val dm = android.util.DisplayMetrics()
                    @Suppress("DEPRECATION")
                    wm.defaultDisplay.getRealMetrics(dm)
                    params.x = (initialX + event.rawX - x).toInt().coerceIn(0, (dm.widthPixels - panel.width).coerceAtLeast(0))
                    params.y = (initialY + event.rawY - y).toInt().coerceIn(0, (dm.heightPixels - panel.height).coerceAtLeast(0))
                    runCatching { wm.updateViewLayout(panel, params) }; panel.post { measureBounds() }; true
                }
                MotionEvent.ACTION_UP -> { if (!dragged) orb.performClick(); true }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> measureBounds() }
    }
    private fun bounce(view: View) {
        view.animate().cancel()
        view.scaleX = .82f; view.scaleY = .82f
        view.animate().scaleX(1f).scaleY(1f).setDuration(380)
            .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
    }
    private fun measureBounds() {
        if (!shown || !panel.isAttachedToWindow) return
        val location = IntArray(2); panel.getLocationOnScreen(location)
        bounds.set(location[0], location[1], location[0] + panel.width, location[1] + panel.height)
    }
    fun show() {
        if (shown) return
        wm.addView(panel, params); shown = true
        panel.post { measureBounds() }
    }
    private fun setTextIfChanged(view: android.widget.TextView, text: String) { if (view.text.toString() != text) view.text = text }
    fun update(state: LiveUiState) {
        setTextIfChanged(listen, if (state.userFocus && state.phase == "Dinliyor") "Dinliyorum…" else "Beni dinle")
        setTextIfChanged(status, when {
            state.status.contains("ses tanıma kullanılamıyor") -> "Ses tanıma yok"
            state.approval.isNotBlank() -> "Onaylıyor musunuz?"
            state.phase == "Dinliyor" && state.waitReason.isNotBlank() -> "Dinliyorum • " + state.waitReason
            state.phase == "Dinliyor" && state.userFocus -> "Seni dinliyorum"
            else -> state.phase
        })
        setTextIfChanged(approvalText, state.approval)
        val desiredWidth = dp(if (state.approval.isNotBlank()) 230 else 112)
        if (params.width != desiredWidth) { params.width = desiredWidth; if (shown) runCatching { wm.updateViewLayout(panel, params) } }
        timer.visibility = if (state.remaining > 0) View.VISIBLE else View.GONE
        if (state.remaining > 0) setTextIfChanged(timer, "%02d:%02d".format(state.remaining / 60, state.remaining % 60))
        step.visibility = if (state.planProgress.isNotBlank() || state.taskStep.isNotBlank()) View.VISIBLE else View.GONE
        setTextIfChanged(step, listOf(state.planProgress, state.taskStep).filter { it.isNotBlank() }.joinToString("\n"))
        approvalText.visibility = if (state.approval.isNotBlank()) View.VISIBLE else View.GONE
        approvalRow.visibility = approvalText.visibility
        yes.isEnabled = state.phase != "Uyguluyor"
        no.isEnabled = yes.isEnabled
        orb.react(state)
        setTextIfChanged(mic, if (state.mic) "Mik ✓" else "Mik —")
        setTextIfChanged(sound, if (state.speaker) "Ses ✓" else "Ses —")
    }
    fun close() {
        if (shown) runCatching { wm.removeViewImmediate(panel) }
        shown = false; LiveFinger.origin = null; bounds.setEmpty(); LiveFinger.close()
    }
}



