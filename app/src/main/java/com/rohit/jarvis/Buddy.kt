package com.rohit.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The home-screen buddy: a small 3D-looking robot that lives ON the home screen only
 * (it disappears the moment you open any other app). It walks, climbs, dances, knocks on the glass like a
 * man trapped inside your phone, and you can grab it, drag it, and throw it around.
 */
object Buddy {
    private class Act(
        val id: String, val weight: Int, val minT: Float, val maxT: Float,
        val start: () -> Unit, val tick: (t: Float, dt: Float) -> Unit,
    )

    private enum class Mode { ACT, DRAG, FLY }

    private const val BASE_DP = 92f
    private val main = Handler(Looper.getMainLooper())

    private var svc: AccessibilityService? = null
    private var wm: WindowManager? = null
    private var view: RobotView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var homePkgs: Set<String> = emptySet()
    private var onHome = false
    private var preview = false
    private var running = false

    // ---- world (pixels)
    private var sw = 1080f
    private var sh = 2400f
    private var s = 200f                 // robot height in px
    private var x = 300f
    private var y = 2000f                // feet
    private var vx = 0f
    private var vy = 0f
    private var facing = 1f
    private var floorY = 2000f
    private var time = 0f
    private var last = 0L
    private var mode = Mode.ACT
    private var spin = 0f
    private var flyAct = false           // the current act is a jump that ends on landing
    private var squashT = 0f
    private var lastW = 0
    private var lastH = 0
    private var lastLx = Int.MIN_VALUE
    private var lastLy = Int.MIN_VALUE

    // ---- acts
    private val acts = ArrayList<Act>()
    private var cur: Act? = null
    private var actT = 0f
    private var actDur = 0f
    private var finished = false
    private val recent = ArrayList<String>()
    private var st = 0
    private var tx = 0f
    private var ph = 0f
    private var keep = 0f
    private var knocks = 0
    private var nextRipple = 0f
    private var wallRight = false
    private var climbTop = 0f
    private var variant = 0
    private var dropOff = false
    private var levelY = 0f
    private var lastIconAct = -10f

    // ---- touch
    private var downX = 0f
    private var downY = 0f
    private var grabDX = 0f
    private var grabDY = 0f
    private var moved = false
    private var vt: VelocityTracker? = null
    private var calibrating = false
    private var dragVx = 0f
    private var prevDragX = 0f
    private var lastWord = 0
    private var mouthT = 0f
    private var bannerUntil = 0L
    private val longPress = Runnable { onLongPress() }

    // =============================================================== lifecycle

    fun attach(service: AccessibilityService) {
        svc = service
        wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            homePkgs = service.packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.toSet()
        } catch (_: Exception) {}
        if (acts.isEmpty()) buildActs()
    }

    fun detach() {
        hide()
        svc = null; wm = null
    }

    /** Called for every window change: show the robot on the home screen, hide it everywhere else. */
    fun onForeground(pkg: String?) {
        val service = svc ?: return
        if (pkg == null) return
        if (pkg == "com.android.systemui" || pkg == "android" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        onHome = homePkgs.contains(pkg)
        if (!preview) main.post { if (onHome && Prefs(service).buddyOn) show() else hide() }
    }

    /** Settings changed (on/off, size, floor). */
    fun settingsChanged() {
        val service = svc ?: return
        main.post {
            if (!Prefs(service).buddyOn && !preview) { hide(); return@post }
            if (view != null) { hide(); if (onHome || preview) show() }
        }
    }

    fun preview() {
        if (svc == null) return
        preview = true
        main.post { show() }
        main.postDelayed({ preview = false; if (!onHome) hide() }, 25_000)
    }

    fun bringHome() {
        main.post {
            x = sw * 0.5f; y = floorY; vx = 0f; vy = 0f; mode = Mode.ACT; cur = null
        }
    }

    fun startCalibration() {
        calibrating = true
        preview()
    }

    // ================================================================== window

    private fun metrics(service: Context) {
        val dens = service.resources.displayMetrics.density
        val w = wm ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            val b = w.maximumWindowMetrics.bounds
            sw = b.width().toFloat(); sh = b.height().toFloat()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION") w.defaultDisplay.getRealMetrics(dm)
            sw = dm.widthPixels.toFloat(); sh = dm.heightPixels.toFloat()
        }
        val p = Prefs(service)
        s = BASE_DP * dens * p.buddySize.coerceIn(40, 240) / 100f
        floorY = sh * p.buddyFloor.coerceIn(40, 98) / 100f
    }

    private fun show() {
        val service = svc ?: return
        if (view != null) return
        metrics(service)
        y = floorY
        if (x < s || x > sw) x = sw * 0.3f
        val v = RobotView(service)
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        v.unit = s / 108f
        lastW = (s * 1.45f).toInt(); lastH = (s * 1.5f).toInt()
        val params = WindowManager.LayoutParams(
            lastW, lastH, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        params.x = (x - lastW / 2f).toInt(); params.y = (y - lastH + 4f).toInt()
        v.setOnTouchListener { _, ev -> touch(ev) }
        try {
            wm?.addView(v, params)
            view = v; lp = params
            lastLx = Int.MIN_VALUE; lastLy = Int.MIN_VALUE
            mode = Mode.ACT; cur = null
            running = true
            last = SystemClock.uptimeMillis()
            main.removeCallbacks(loop)
            main.post(loop)
        } catch (_: Exception) { view = null }
    }

    private fun hide() {
        running = false
        main.removeCallbacks(loop)
        main.removeCallbacks(longPress)
        view?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        view = null; lp = null
        cur = null; mode = Mode.ACT
    }

    // ==================================================================== loop

    private val loop = object : Runnable {
        override fun run() {
            val v = view ?: return
            if (!running) return
            val service = svc ?: return
            val now = SystemClock.uptimeMillis()
            var dt = (now - last) / 1000f
            last = now
            if (dt > 0.05f) dt = 0.05f
            val pm = service.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) { main.postDelayed(this, 1000); return }
            try { step(v, dt); render(v) } catch (t: Throwable) { CrashLog.add("buddy", t) }
            main.postDelayed(this, 33)
        }
    }

    private fun render(v: RobotView) {
        val params = lp ?: return
        v.time = time
        v.unit = s / 108f
        if (bannerUntil != 0L && SystemClock.uptimeMillis() > bannerUntil) { bannerUntil = 0L; if (!calibrating) v.banner = null }
        if (calibrating) v.banner = "Drag me to the JARVIS icon, then hold"
        val nx = (x - lastW / 2f).toInt()
        val ny = (y - lastH + 4f).toInt()
        if (nx != lastLx || ny != lastLy) {
            params.x = nx; params.y = ny
            try { wm?.updateViewLayout(v, params) } catch (_: Exception) {}
            lastLx = nx; lastLy = ny
        }
        v.invalidate()
    }

    private fun step(v: RobotView, dt: Float) {
        time += dt
        val p = v.pose
        p.reset()
        val g = 14f * s

        when (mode) {
            Mode.DRAG -> {
                dragVx = dragVx * 0.8f + ((x - prevDragX) / max(dt, 0.001f)) * 0.2f
                prevDragX = x
                p.lhx = -9f; p.lhy = -98f; p.rhx = 9f; p.rhy = -98f
                p.lfx = -6f + sin(time * 5f) * 3f; p.lfy = 6f + cos(time * 4f) * 2f
                p.rfx = 6f + cos(time * 5f) * 3f; p.rfy = 6f + sin(time * 4f) * 2f
                p.eyes = 5; p.mouth = 4
                p.rot = (dragVx * 0.012f).coerceIn(-22f, 22f)
                p.offY = 6f
                v.shadow = 0.4f
            }
            Mode.FLY -> {
                vy += g * dt
                x += vx * dt; y += vy * dt
                if (x < s * 0.5f) { x = s * 0.5f; vx = -vx * 0.65f; spin = -spin }
                if (x > sw - s * 0.5f) { x = sw - s * 0.5f; vx = -vx * 0.65f; spin = -spin }
                if (y < s) { y = s; vy = -vy * 0.5f }
                rotKeep += spin * dt
                p.rot = rotKeep
                flyPose(p)
                v.shadow = (1f - (floorY - y) / sh * 2f).coerceIn(0.25f, 1f)
                if (y >= floorY) {
                    y = floorY
                    val impact = abs(vy)
                    if (impact > 9f * s && !flyAct) { maxImpact = max(maxImpact, impact); vy = -vy * 0.38f; vx *= 0.75f; squashT = 0.25f; spin *= 0.5f }
                    else land(impact)
                }
            }
            Mode.ACT -> {
                if (y < floorY - 6f && cur?.id != "climb") { mode = Mode.FLY; vy = 0f; flyAct = false; spin = 0f; rotKeep = 0f; return }
                reactToJarvis()
                if (cur == null || finished || actT >= actDur) pickNext()
                val a = cur
                if (a != null) { actT += dt; a.tick(actT, dt) }
                x = x.coerceIn(s * 0.5f, sw - s * 0.5f)
                v.shadow = 1f
            }
        }

        if (squashT > 0f) {
            squashT -= dt
            p.squash = 1f - 0.22f * sin(PI.toFloat() * (1f - (squashT / 0.25f).coerceIn(0f, 1f)))
        }
        // ripples age
        val it = v.ripples.iterator()
        while (it.hasNext()) { val r = it.next(); r[2] += dt * 1.6f; if (r[2] >= 1f) it.remove() }
    }

    private var rotKeep = 0f
    private var maxImpact = 0f

    private fun flyPose(p: Pose) {
        val k = sin(time * 14f)
        p.lhx = -22f + k * 5f; p.lhy = -74f - k * 6f; p.rhx = 22f - k * 5f; p.rhy = -74f + k * 6f
        p.lfx = -9f + k * 4f; p.lfy = -6f; p.rfx = 9f - k * 4f; p.rfy = -9f
        p.eyes = 5; p.mouth = 4
        p.squash = 1.06f
    }

    private fun land(impact0: Float) {
        val impact = max(impact0, maxImpact)
        maxImpact = 0f
        y = floorY; vy = 0f; vx = 0f; spin = 0f; rotKeep = 0f
        mode = Mode.ACT
        squashT = 0.25f
        if (flyAct) { flyAct = false; finished = true; return }
        cur = null
        if (impact > 10f * s) startAct("dizzy") else pickNext()
    }

    // ================================================================ acts

    private fun byId(id: String) = acts.firstOrNull { it.id == id }

    private fun startAct(id: String) { byId(id)?.let { begin(it) } }

    private fun begin(a: Act) {
        cur = a; actT = 0f; finished = false
        actDur = a.minT + Random.nextFloat() * (a.maxT - a.minT)
        st = 0; ph = 0f; keep = 0f; knocks = 0; nextRipple = 0f
        a.start()
        recent.add(a.id); while (recent.size > 5) recent.removeAt(0)
    }

    /** Random, never the same as one of the last few actions, so it never feels repetitive. */
    private fun pickNext() {
        val hasIcon = svc?.let { Prefs(it).iconX > 0f } ?: false
        if (hasIcon && time - lastIconAct > 18f && y >= floorY - 6f) { byId("climb")?.let { begin(it); return } }
        val pool = acts.filter { it.weight > 0 && it.id !in recent && !(it.id == "climb" && !hasIcon && Random.nextInt(3) != 0) }
            .ifEmpty { acts.filter { it.weight > 0 && it.id != recent.lastOrNull() } }
        var roll = Random.nextInt(pool.sumOf { it.weight })
        for (a in pool) { roll -= a.weight; if (roll < 0) { begin(a); return } }
        begin(pool.first())
    }

    private fun reactToJarvis() {
        val state = Bus.state.value
        val id = cur?.id
        if (state == JState.LISTENING && id != "listen") startAct("listen")
        else if (state == JState.SPEAKING && id != "talk" && id != "listen") startAct("talk")
        else if ((id == "listen" && state != JState.LISTENING) || (id == "talk" && state != JState.SPEAKING)) finished = true
    }

    private fun pose(): Pose = view?.pose ?: Pose()

    private fun moveToward(target: Float, speed: Float, dt: Float): Boolean {
        val d = target - x
        if (abs(d) <= speed * dt) { x = target; return true }
        facing = if (d > 0) 1f else -1f
        x += facing * speed * dt
        return false
    }

    private fun walkPose(p: Pose, phase: Float, amp: Float, swing: Float) {
        val a = sin(phase); val b = -a
        p.lfy = -max(0f, a) * amp; p.rfy = -max(0f, b) * amp
        p.lfx = -8f + a * 3f; p.rfx = 8f + b * 3f
        p.lhx = -21f + a * swing * 0.3f; p.rhx = 21f + b * swing * 0.3f
        p.lhy = -30f - a * swing; p.rhy = -30f - b * swing
        p.hipY = -30f + abs(a) * 1.6f
        p.lean = facing * 3f
    }

    private fun sitPose(p: Pose) {
        p.hipY = -11f
        p.lfx = -15f; p.lfy = -1f; p.rfx = 15f; p.rfy = -1f
        p.lhx = -17f; p.lhy = -14f; p.rhx = 17f; p.rhy = -14f
    }

    private fun ripple(px: Float, py: Float) { view?.ripples?.add(floatArrayOf(px, py, 0f)) }

    private fun buildActs() {
        fun add(id: String, w: Int, a: Float, b: Float, start: () -> Unit = {}, tick: (Float, Float) -> Unit) = acts.add(Act(id, w, a, b, start, tick))

        add("walk", 10, 4f, 9f, { tx = (x + (Random.nextFloat() * 2f - 1f) * 3.2f * s).coerceIn(s, sw - s) }) { _, dt ->
            val p = pose(); ph += dt * 8f
            if (moveToward(tx, 1.1f * s, dt)) finished = true
            walkPose(p, ph, 8f, 9f)
        }
        add("run", 6, 3f, 6f, { tx = (x + (Random.nextFloat() * 2f - 1f) * 4f * s).coerceIn(s, sw - s) }) { _, dt ->
            val p = pose(); ph += dt * 15f
            if (moveToward(tx, 2.6f * s, dt)) finished = true
            walkPose(p, ph, 10f, 20f); p.lean = facing * 12f; p.mouth = 5; p.eyes = 2
        }
        add("wave", 8, 2.6f, 3.6f) { t, _ ->
            val p = pose(); p.eyes = 2; p.hearts = t > 0.5f; p.blush = true
            p.rhx = 19f + sin(t * 9f) * 6f; p.rhy = -76f + cos(t * 9f) * 3f; p.headTilt = sin(t * 3f) * 5f
        }
        add("dance", 8, 4f, 6.5f) { t, _ ->
            val p = pose(); val k = sin(t * 6.5f)
            p.hipY = -30f + abs(k) * 3f; p.lean = k * 9f; p.eyes = 2; p.mouth = 5; p.notes = true
            p.lhx = -22f; p.lhy = -64f + k * 12f; p.rhx = 22f; p.rhy = -64f - k * 12f
            p.lfy = -max(0f, k) * 5f; p.rfy = -max(0f, -k) * 5f; p.headTilt = k * 6f
        }
        add("jump", 6, 1f, 1.5f, { mode = Mode.FLY; vy = -5.4f * s; vx = facing * 0.6f * s; spin = 0f; flyAct = true; rotKeep = 0f }) { _, _ -> }
        add("backflip", 4, 1f, 1.5f, { mode = Mode.FLY; vy = -5.9f * s; vx = facing * 0.8f * s; spin = -facing * 427f; flyAct = true; rotKeep = 0f }) { _, _ -> }
        add("sit_bored", 7, 5f, 8f) { t, _ ->
            val p = pose(); sitPose(p)
            p.eyes = if (t % 4f < 0.3f) 1 else 6; p.mouth = 3
            p.lookX = sin(t * 1.3f) * 1.4f; p.headTilt = sin(t * 0.9f) * 6f
            if (t > 1.5f) { p.rhx = 12f; p.rhy = -50f + sin(t * 2f) * 1.5f }
            if (t % 5f in 2.6f..3.8f) { p.mouth = 4; p.eyes = 1 }
        }
        add("sleep", 5, 6f, 9f) { t, _ ->
            val p = pose(); p.rot = 90f * (if (facing > 0) 1f else -1f); p.offY = 36f
            p.eyes = 1; p.mouth = 3; p.zzz = true
            p.lhx = -14f; p.lhy = -20f; p.rhx = 14f; p.rhy = -20f
            p.scale = 1f + 0.02f * sin(t * 2.2f)
            if (t > actDur - 1.3f) { p.rot = 0f; p.offY = 0f; p.eyes = 6; p.rhx = 14f; p.rhy = -90f; p.lhx = -14f; p.lhy = -90f; p.mouth = 4 }
        }
        add("knock", 7, 3.6f, 4.6f) { t, _ ->
            val p = pose(); p.scale = 1.14f; p.eyes = 5; p.mouth = 4; p.exclaim = t < 0.9f
            val k = sin(t * 11f)
            p.rhx = 12f + max(0f, k) * 3f; p.rhy = -62f
            p.lhx = -21f; p.lhy = -30f
            if (k > 0.97f && t < 3f) { ripple(12f, -62f); knocks++ }
            if (t > 3f) { p.lookX = sin(t * 3f); p.mouth = 3 }
        }
        add("push_glass", 6, 4.2f, 5.2f) { t, _ ->
            val p = pose(); p.scale = 1.1f
            p.lhx = -15f; p.lhy = -58f; p.rhx = 15f; p.rhy = -58f
            if (t < 3.2f) { p.eyes = 6; p.mouth = 2; p.sweat = true; p.lean = -3f; p.offX = sin(t * 38f) * 0.8f
                if (t >= nextRipple) { ripple(-15f, -58f); ripple(15f, -58f); nextRipple = t + 0.55f } }
            else { p.eyes = 3; p.mouth = 2; p.lhy = -40f; p.rhy = -40f; p.lhx = -19f; p.rhx = 19f; p.lean = 6f; p.sweat = true }
        }
        add("peek", 6, 3.6f, 4.6f) { t, _ ->
            val p = pose(); val k = (min(t, 1f) * (if (t > actDur - 0.8f) (actDur - t) / 0.8f else 1f)).coerceIn(0f, 1f)
            p.scale = 1f + 0.3f * k; p.eyes = 5; p.lookX = sin(t * 2.4f) * 1.4f; p.lookY = 0.6f
            p.blush = true; p.mouth = if (t > 1.5f) 0 else 4
            p.rhx = 19f + sin(t * 8f) * 4f; p.rhy = if (t > 1.6f) -74f else -30f
        }
        add("cry", 4, 4f, 5.5f) { t, _ ->
            val p = pose(); sitPose(p); p.tears = true; p.eyes = 3; p.mouth = 2
            p.lhx = -9f; p.lhy = -50f; p.rhx = 9f; p.rhy = -50f; p.offX = sin(t * 28f) * 0.5f; p.headTilt = sin(t * 3f) * 4f
        }
        add("laugh", 6, 3f, 4f) { t, _ ->
            val p = pose(); val k = sin(t * 26f)
            p.eyes = 2; p.mouth = 5; p.lean = -7f; p.offY = k * 0.9f; p.hearts = true
            p.lhx = -9f; p.lhy = -36f; p.rhx = 9f; p.rhy = -36f
        }
        add("dizzy", 0, 3f, 3.6f) { t, _ ->
            val p = pose(); p.stars = true; p.eyes = 4; p.mouth = 4
            p.lean = sin(t * 4f) * 11f; p.rot = sin(t * 4f) * 4f
            p.lhx = -26f; p.lhy = -46f + sin(t * 4f) * 4f; p.rhx = 26f; p.rhy = -46f - sin(t * 4f) * 4f
            p.lfx = -10f + sin(t * 4f) * 4f; p.rfx = 10f + sin(t * 4f) * 4f
        }
        add("stretch", 6, 2.8f, 3.4f) { t, _ ->
            val p = pose(); val k = sin(min(t / 1.2f, 1f) * (PI.toFloat() / 2f))
            p.lhx = -12f; p.lhy = -30f - 70f * k; p.rhx = 12f; p.rhy = -30f - 70f * k
            p.lean = -6f * k; p.eyes = 1; p.mouth = 4; p.offY = -1f * k
            if (t > 2.1f) { p.lhy = -30f; p.rhy = -30f; p.eyes = 2; p.mouth = 0 }
        }
        add("look_around", 7, 3.2f, 4.2f) { t, _ ->
            val p = pose(); p.rhx = 11f; p.rhy = -76f; p.lookX = sin(t * 2.2f) * 1.6f
            p.headTilt = sin(t * 2.2f) * 9f; p.lean = sin(t * 2.2f) * 4f; p.eyes = 6; p.mouth = 3
        }
        add("shrug", 6, 2.2f, 3f) { t, _ ->
            val p = pose(); val k = sin(min(t * 4f, 1f) * (PI.toFloat() / 2f))
            p.lhx = -21f - 8f * k; p.lhy = -30f - 12f * k; p.rhx = 21f + 8f * k; p.rhy = -30f - 12f * k
            p.mouth = 3; p.question = true; p.headTilt = sin(t * 3f) * 7f; p.eyes = 6
        }
        add("scared", 5, 2.6f, 3.4f) { t, _ ->
            val p = pose(); p.lhx = -11f; p.lhy = -66f; p.rhx = 11f; p.rhy = -66f; p.offX = sin(t * 34f) * 0.8f
            p.eyes = 5; p.mouth = 4; p.sweat = true; p.exclaim = true; p.lean = -6f
            p.lfx = -9f; p.rfx = 9f; p.lookX = sin(t * 5f)
        }
        add("flex", 5, 3f, 4f) { t, _ ->
            val p = pose(); val k = sin(t * 3f)
            p.lhx = -24f; p.lhy = -64f + k * 3f; p.rhx = 24f; p.rhy = -64f + k * 3f
            p.hipY = -30f + abs(k) * 1.5f; p.eyes = 2; p.mouth = 5; p.lean = k * 3f; p.hearts = t > 1.4f
        }
        add("peekaboo", 5, 3f, 3.8f) { t, _ ->
            val p = pose()
            if (t < 1.4f) { p.lhx = -5f; p.lhy = -76f; p.rhx = 5f; p.rhy = -76f; p.eyes = 1 }
            else { p.lhx = -26f; p.lhy = -62f; p.rhx = 26f; p.rhy = -62f; p.eyes = 5; p.mouth = 5; p.exclaim = true; p.scale = 1.1f }
        }
        add("sing", 5, 4f, 5.5f) { t, _ ->
            val p = pose(); p.rhx = 9f; p.rhy = -70f; p.lhx = -22f - sin(t * 3f) * 4f; p.lhy = -62f + sin(t * 3f) * 8f
            p.eyes = 2; p.mouth = 1; p.mouthOpen = 0.5f + 0.5f * abs(sin(t * 9f)); p.notes = true; p.lean = sin(t * 3f) * 4f
        }
        add("one_leg", 4, 3f, 4f) { t, _ ->
            val p = pose(); val k = sin(t * 5f)
            p.lfy = -16f; p.lfx = -12f; p.lhx = -30f; p.lhy = -50f + k * 8f; p.rhx = 30f; p.rhy = -50f - k * 8f
            p.lean = k * 6f; p.eyes = 6; p.mouth = 3; p.sweat = t > 2f
        }
        add("sneak", 5, 4f, 6f, { tx = (x + (Random.nextFloat() * 2f - 1f) * 2.5f * s).coerceIn(s, sw - s) }) { _, dt ->
            val p = pose(); ph += dt * 5f
            if (moveToward(tx, 0.55f * s, dt)) finished = true
            walkPose(p, ph, 6f, 2f); p.lean = facing * 10f; p.rhx = 8f; p.rhy = -70f; p.mouth = 3; p.eyes = 6; p.lookX = -facing
        }
        add("write_glass", 5, 4f, 5f) { t, _ ->
            val p = pose(); p.scale = 1.08f; val a = t * 3.2f
            p.rhx = 8f + cos(a) * 11f; p.rhy = -64f + sin(a) * 8f; p.lookX = cos(a); p.lookY = sin(a) * 0.5f; p.eyes = 6; p.mouth = 0
            if (t >= nextRipple) { view?.ripples?.add(floatArrayOf(p.rhx, p.rhy, 0.7f)); nextRipple = t + 0.12f }
        }
        add("climb", 3, 70f, 70f, {
            st = 0; keep = 0f; dropOff = false; wallRight = Random.nextBoolean(); lastIconAct = time
            val has = (svc?.let { Prefs(it).iconX > 0f } ?: false)
            variant = if (has) Random.nextInt(5) else 5 + Random.nextInt(2)
        }) { t, dt -> climbTick(t, dt) }

        // ---- reactions to JARVIS (never picked at random)
        add("listen", 0, 600f, 600f) { t, _ ->
            val p = pose(); p.rhx = 17f; p.rhy = -80f; p.headTilt = -9f; p.eyes = 5; p.lookX = 0.8f; p.lean = -3f; p.question = false
            p.hearts = false; p.mouth = 3; p.offY = -abs(sin(t * 3f)) * 0.6f
        }
        add("talk", 0, 600f, 600f) { t, _ ->
            val p = pose()
            val wt = Bus.wordTick.value
            if (wt != lastWord) { lastWord = wt; mouthT = 1f }
            mouthT *= 0.84f
            p.mouth = 1; p.mouthOpen = mouthT
            val k = sin(t * 5f)
            p.lhx = -24f; p.lhy = -48f + k * 9f; p.rhx = 24f; p.rhy = -48f - k * 9f
            p.eyes = when (Bus.mood.value) { Mood.HAPPY -> 2; Mood.SAD -> 3; Mood.SURPRISED -> 5; else -> 0 }
            p.headTilt = k * 4f; p.hipY = -30f + abs(k) * 1.2f
        }
    }

    /**
     * Things the robot does WITH your JARVIS icon (variants):
     *  0 climb up, sit on top and wave, jump off      1 hang from the top edge, swing, drop
     *  2 climb to the icon and hug it, climb back down 3 dance on top of it, climb back down
     *  4 knock on the icon like a door, then climb down   5 (no icon spot) cling to the screen edge, panic, fall
     *  6 (no icon spot) cling to the edge and look around, climb back down
     */
    private fun climbTick(t: Float, dt: Float) {
        val p = pose()
        val service = svc ?: return
        val prefs = Prefs(service)
        val hasIcon = prefs.iconX > 0f
        val half = 0.42f * s
        val iconTop = prefs.iconY - half
        val side = if (prefs.iconX >= x) 1f else -1f
        when (st) {
            0 -> {                                                   // walk to the foot of the icon
                tx = if (hasIcon) (prefs.iconX + half + 0.32f * s).coerceIn(s * 0.5f, sw - s * 0.5f)
                else if (wallRight) sw - s * 0.5f else s * 0.5f
                ph += dt * 9f
                if (moveToward(tx, 1.5f * s, dt)) {
                    st = 1; keep = 0f
                    levelY = when {
                        !hasIcon -> sh * (0.3f + Random.nextFloat() * 0.3f)
                        variant == 1 -> iconTop + 0.8f * s
                        variant == 2 || variant == 4 -> prefs.iconY + 0.45f * s
                        else -> iconTop + 0.1f * s
                    }.coerceIn(s, floorY - 0.6f * s)
                } else walkPose(p, ph, 8f, 10f)
            }
            1 -> {                                                   // climb up like a ladder
                ph += dt * 6.5f
                y -= 1.0f * s * dt
                ladder(p, ph)
                p.sweat = keep > 2.5f
                keep += dt
                if (y <= levelY) { y = levelY; st = 2; keep = 0f }
            }
            2 -> {
                keep += dt
                when (variant) {
                    0 -> {
                        moveToward(prefs.iconX, 0.8f * s, dt)
                        sitPose(p); p.lfy = -1f + sin(keep * 4f) * 2f; p.rfy = -1f - sin(keep * 4f) * 2f
                        p.eyes = 2; p.hearts = keep > 1f
                        p.rhx = 19f + sin(keep * 8f) * 6f; p.rhy = -76f + cos(keep * 8f) * 3f; p.lookX = sin(keep * 1.5f)
                        if (keep > 3.4f) { dropOff = true; st = 3 }
                    }
                    1 -> {
                        val k = sin(keep * 3f)
                        p.lhx = -9f; p.rhx = 9f; p.lhy = -104f; p.rhy = -104f
                        p.lfy = -4f + k * 3f; p.rfy = -4f - k * 3f; p.lfx = -8f + k * 4f; p.rfx = 8f + k * 4f
                        p.eyes = 6; p.mouth = 5; p.offX = k * 1.4f; p.sweat = keep > 2f
                        if (keep > 3.8f) { dropOff = true; st = 3 }
                    }
                    2 -> {                                           // hug the icon
                        facing = side
                        p.lhx = side * 20f; p.lhy = -52f; p.rhx = side * 14f; p.rhy = -40f
                        p.lean = side * 5f; p.eyes = 2; p.blush = true; p.hearts = true; p.headTilt = side * 7f
                        p.hipY = -30f + sin(keep * 2f) * 0.8f
                        if (keep > 3.4f) st = 3
                    }
                    3 -> {                                           // dance on top
                        val k = sin(keep * 6.5f)
                        p.hipY = -30f + abs(k) * 3f; p.lean = k * 9f; p.eyes = 2; p.mouth = 5; p.notes = true
                        p.lhx = -22f; p.lhy = -64f + k * 12f; p.rhx = 22f; p.rhy = -64f - k * 12f
                        p.lfy = -max(0f, k) * 5f; p.rfy = -max(0f, -k) * 5f
                        if (keep > 3.6f) { dropOff = Random.nextBoolean(); st = 3 }
                    }
                    4 -> {                                           // knock on the icon
                        facing = side
                        val k = sin(keep * 11f)
                        p.rhx = side * (13f + max(0f, k) * 3f); p.rhy = -58f; p.lhx = -side * 20f; p.lhy = -30f
                        p.eyes = 5; p.mouth = 4; p.lean = side * 4f
                        if (k > 0.97f && keep < 2.2f) ripple(side * 19f, -58f)
                        if (keep > 2.2f) { p.question = true; p.mouth = 3; p.lookX = side; p.eyes = 6 }
                        if (keep > 3.6f) st = 3
                    }
                    5 -> {                                           // cling to the screen edge, scared
                        p.lhx = -12f; p.rhx = 12f; p.lhy = -88f; p.rhy = -88f; p.lfy = -3f; p.rfy = -3f
                        p.eyes = 5; p.mouth = 4; p.lookY = 1f; p.exclaim = true; p.offX = sin(keep * 30f) * 0.6f; p.sweat = true
                        if (keep > 2.4f) { dropOff = true; st = 3 }
                    }
                    else -> {                                        // cling and look around
                        p.lhx = -12f; p.rhx = 12f; p.lhy = -88f; p.rhy = -88f; p.lfy = -3f; p.rfy = -3f
                        p.eyes = 6; p.mouth = 3; p.lookX = sin(keep * 2f) * 1.6f; p.headTilt = sin(keep * 2f) * 8f
                        if (keep > 3.2f) st = 3
                    }
                }
            }
            3 -> {
                if (dropOff) {                                       // let go: fall (and maybe get dizzy)
                    mode = Mode.FLY; vy = -1.2f * s; vx = facing * 0.5f * s; spin = 0f; flyAct = false; rotKeep = 0f; maxImpact = 0f
                    finished = true
                } else st = 4
            }
            else -> {                                                // climb back down, carefully
                ph += dt * 6f
                y += 0.9f * s * dt
                ladder(p, -ph)
                if (y >= floorY) { y = floorY; finished = true }
            }
        }
    }

    private fun ladder(p: Pose, phase: Float) {
        val a = sin(phase)
        p.lhx = -12f; p.rhx = 12f; p.lhy = -88f - a * 8f; p.rhy = -88f + a * 8f
        p.lfy = -max(0f, a) * 7f - 3f; p.rfy = -max(0f, -a) * 7f - 3f; p.lfx = -9f; p.rfx = 9f
        p.eyes = 6; p.mouth = 3; p.lookY = -1f
    }

    fun iconSpotSet(): Boolean = svc?.let { Prefs(it).iconX > 0f } ?: false

    fun clearIconSpot() { svc?.let { Prefs(it).iconX = -1f; Prefs(it).iconY = -1f } }

    // ================================================================= touch

    private fun touch(ev: MotionEvent): Boolean {
        val v = view ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; moved = false
                grabDX = x - ev.rawX; grabDY = y - ev.rawY
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(ev)
                main.postDelayed(longPress, 700)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(ev)
                val slop = ViewConfiguration.get(v.context).scaledTouchSlop
                if (!moved && hypot(ev.rawX - downX, ev.rawY - downY) > slop) {
                    moved = true
                    main.removeCallbacks(longPress)
                    mode = Mode.DRAG; cur = null; flyAct = false; prevDragX = x
                }
                if (mode == Mode.DRAG) {
                    x = (ev.rawX + grabDX).coerceIn(s * 0.3f, sw - s * 0.3f)
                    y = (ev.rawY + grabDY).coerceIn(s, sh)
                    if (calibrating) { main.removeCallbacks(longPress); main.postDelayed(longPress, 900) }   // hold still = save
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(longPress)
                val tracker = vt
                if (moved && mode == Mode.DRAG) {
                    tracker?.computeCurrentVelocity(1000)
                    val cap = 30f * s
                    vx = ((tracker?.xVelocity ?: 0f) * 0.9f).coerceIn(-cap, cap)
                    vy = ((tracker?.yVelocity ?: 0f) * 0.9f).coerceIn(-cap, cap)
                    spin = (vx / s) * 40f
                    rotKeep = 0f; maxImpact = 0f; flyAct = false; mode = Mode.FLY
                } else if (!moved && ev.actionMasked == MotionEvent.ACTION_UP) tap()
                tracker?.recycle(); vt = null
            }
        }
        return true
    }

    /** Tap = the robot waves and starts listening (if JARVIS is on). */
    private fun tap() {
        val service = svc ?: return
        if (mode == Mode.ACT) { startAct("wave") }
        if (Bus.state.value != JState.OFF) {
            try { JarvisService.listen(service) } catch (_: Throwable) {}
        }
    }

    private fun onLongPress() {
        val service = svc ?: return
        if (moved && !calibrating) return
        if (calibrating) {
            val prefs = Prefs(service)
            prefs.iconX = x; prefs.iconY = y - 0.45f * s
            calibrating = false
            view?.banner = "Icon spot saved ✓"
            bannerUntil = SystemClock.uptimeMillis() + 2500
            lastIconAct = time - 12f                     // he will go and play with the icon very soon
            // let go where he is: he falls to the floor, then runs to the icon
            mode = Mode.FLY; vy = 0f; vx = 0f; flyAct = false
        } else if (mode == Mode.ACT) startAct("laugh")
    }
}
