package com.rohit.jarvis

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The floating "Dynamic Island". It is a system overlay, so it stays on top of every app
 * (and the home screen) even when the JARVIS app itself is closed.
 *  - tap        = talk
 *  - long-press = open the quick-actions panel (talk, chat, studio, reminders, torch, settings, app, off)
 *  - size and height are adjustable in Settings
 */
class Island(
    private val ctx: Context,
    private val prefs: Prefs,
    private val onTap: () -> Unit,
    private val onQuick: (String) -> Unit,
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var wrapper: LinearLayout? = null
    private var pill: LinearLayout? = null
    private var panel: LinearLayout? = null
    private var orb: FaceView? = null
    private var bars: BarsView? = null
    private var label: TextView? = null
    private var last = JState.OFF
    private val hidePanel = Runnable { panel?.visibility = View.GONE }

    private fun sw() = prefs.islandW.coerceIn(40, 200) / 100f
    private fun sh() = prefs.islandH.coerceIn(50, 200) / 100f
    private fun dpW(v: Int) = (v * ctx.resources.displayMetrics.density * sw()).toInt()
    private fun dpH(v: Int) = (v * ctx.resources.displayMetrics.density * sh()).toInt()
    private fun dp(v: Int) = dpH(v)

    fun show() = main.post {
        if (wrapper != null || !Settings.canDrawOverlays(ctx)) return@post

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumWidth = 0
            setPadding(dpW(9), dpH(5), dpW(10), dpH(5))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(40).toFloat()
                setStroke(max(1, dp(1) / 2), 0x22FFFFFF)
            }
            elevation = dp(6).toFloat()
            setOnClickListener { onTap() }
            setOnLongClickListener { togglePanel(); true }
        }
        val o = FaceView(ctx)
        box.addView(o, LinearLayout.LayoutParams(dpH(22), dpH(22)))
        val t = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 12f * ctx.resources.displayMetrics.scaledDensity * sh())
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dpW(120)
            setPadding(dpW(7), 0, dpW(5), 0)
            visibility = View.GONE
        }
        box.addView(t)
        // fixed gap = the camera hole (a weighted spacer here made the island stretch across the whole screen)
        box.addView(View(ctx), LinearLayout.LayoutParams(dpW(prefs.islandGap.coerceIn(0, 120)), 1))
        val b = BarsView(ctx)
        box.addView(b, LinearLayout.LayoutParams(dpW(18), dpH(14)))

        // quick-actions panel (hidden until long-press)
        val pn = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(0xEE0B1220.toInt()); cornerRadius = dp(22).toFloat(); setStroke(max(1, dp(1)), 0x3300E5FF)
            }
        }
        val items = listOf(
            "talk" to "🎙\nTalk", "chat" to "💬\nChat", "studio" to "🖼\nStudio", "remind" to "⏰\nRemind",
            "torch" to "🔦\nTorch", "settings" to "⚙\nSettings", "app" to "🏠\nApp", "off" to "⏻\nOff",
        )
        items.chunked(4).forEach { rowItems ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { (id, text) ->
                row.addView(TextView(ctx).apply {
                    this.text = text
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, 11f * ctx.resources.displayMetrics.scaledDensity * sh())
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    background = GradientDrawable().apply { setColor(0xFF16243A.toInt()); cornerRadius = dp(14).toFloat() }
                    setOnClickListener { hidePanelNow(); onQuick(id) }
                }, LinearLayout.LayoutParams(dpW(60), LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            pn.addView(row)
        }

        val wrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(box)
            addView(pn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (prefs.islandY * ctx.resources.displayMetrics.density).toInt()
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            wm.addView(wrap, lp)
            wrapper = wrap; pill = box; panel = pn; orb = o; bars = b; label = t
        } catch (_: Exception) { /* overlay permission revoked */ }
    }

    fun hide() = main.post {
        main.removeCallbacks(hidePanel)
        wrapper?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        wrapper = null; pill = null; panel = null
    }

    /** Re-create the island (used after you change its size or height in Settings). */
    fun refresh() { hide(); main.postDelayed({ show() }, 150) }

    private fun togglePanel() {
        val p = panel ?: return
        if (p.visibility == View.VISIBLE) { hidePanelNow(); return }
        p.visibility = View.VISIBLE
        main.removeCallbacks(hidePanel)
        main.postDelayed(hidePanel, 7000)
    }

    private fun hidePanelNow() {
        main.removeCallbacks(hidePanel)
        panel?.visibility = View.GONE
    }

    /** Change look + text for a new state with a small "pop" animation. */
    fun update(state: JState, text: String = "") = main.post {
        val box = pill ?: return@post
        val changed = state != last
        last = state
        if (changed) {
            TransitionManager.beginDelayedTransition(box, AutoTransition().setDuration(200))
            box.pivotY = 0f
            box.scaleX = 0.88f
            box.animate().scaleX(1f).setDuration(280).setInterpolator(OvershootInterpolator(1.4f)).start()
        }
        orb?.mode = state
        bars?.mode = state
        setLabel(text, state)
    }

    fun setText(text: String) = main.post { setLabel(text, last) }

    private fun setLabel(text: String, state: JState) {
        val t = label ?: return
        val show = prefs.islandText && text.isNotBlank() && state != JState.IDLE && state != JState.OFF
        t.visibility = if (show) View.VISIBLE else View.GONE
        if (show) t.text = text
    }
}

class FaceView(c: Context) : View(c) {
    var mode = JState.IDLE
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    /** A tiny cartoon face: blinks, eyes widen when listening, look up when thinking, mouth flaps when talking. */
    override fun onDraw(canvas: Canvas) {
        val ms = System.currentTimeMillis()
        val col = when (mode) {
            JState.LISTENING -> 0xFF3DFF9A.toInt()
            JState.THINKING -> 0xFFB57CFF.toInt()
            else -> 0xFF35F2FF.toInt()
        }
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h / 2; val r = min(w, h) / 2f

        p.style = Paint.Style.FILL; p.color = 0xFF0B1B2E.toInt()
        canvas.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.12f; p.color = col
        canvas.drawCircle(cx, cy, r * 0.94f, p)

        val blink = (ms % 3800) < 110 || mode == JState.OFF
        val eyeH = (if (blink) 0.06f else if (mode == JState.LISTENING) 0.42f else 0.32f) * r
        val look = if (mode == JState.THINKING) -r * 0.12f else 0f
        p.style = Paint.Style.FILL; p.color = col
        for (dx in listOf(-0.36f, 0.36f)) {
            val ex = cx + dx * r
            val ey = cy - r * 0.15f + look
            canvas.drawRoundRect(RectF(ex - r * 0.14f, ey - eyeH, ex + r * 0.14f, ey + eyeH), r * 0.14f, r * 0.14f, p)
        }

        val my = cy + r * 0.45f
        if (mode == JState.SPEAKING) {
            val open = 0.1f + 0.28f * abs(sin(ms / 85.0)).toFloat()
            canvas.drawOval(RectF(cx - r * 0.24f, my - open * r, cx + r * 0.24f, my + open * r), p)
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.1f; p.strokeCap = Paint.Cap.ROUND
            canvas.drawArc(RectF(cx - r * 0.26f, my - r * 0.2f, cx + r * 0.26f, my + r * 0.12f), 20f, 140f, false, p)
        }
    }
}

class BarsView(c: Context) : View(c) {
    var mode = JState.IDLE
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 700; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val active = mode == JState.LISTENING || mode == JState.SPEAKING || mode == JState.THINKING
        p.color = when (mode) {
            JState.LISTENING -> 0xFF3DFF9A.toInt()
            JState.THINKING -> 0xFFB57CFF.toInt()
            else -> 0xFF00E5FF.toInt()
        }
        val n = 4
        val bw = width / (n * 2f - 1)
        val now = System.currentTimeMillis() / 140.0
        for (i in 0 until n) {
            val h = if (active) 0.3f + 0.7f * abs(sin(now + i * 1.3)).toFloat() else 0.22f
            val bh = height * h
            val left = i * bw * 2
            canvas.drawRoundRect(RectF(left, (height - bh) / 2, left + bw, (height + bh) / 2), bw / 2, bw / 2, p)
        }
    }
}
