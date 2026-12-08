package com.rohit.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Everything the animator can change. Units: robot is ~105 units tall, feet at (0,0), up is negative y. */
class Pose {
    var lhx = -21f; var lhy = -30f; var rhx = 21f; var rhy = -30f      // hand targets
    var lfx = -8f; var lfy = 0f; var rfx = 8f; var rfy = 0f            // foot targets
    var hipY = -30f
    var lean = 0f                                                      // upper body lean (deg)
    var headTilt = 0f
    var lookX = 0f; var lookY = 0f
    var eyes = 0       // 0 open, 1 closed, 2 happy ^ ^, 3 sad, 4 dizzy x, 5 wide, 6 squint
    var mouth = 0      // 0 smile, 1 talk (uses mouthOpen), 2 frown, 3 flat, 4 O, 5 laugh
    var mouthOpen = 0f
    var blush = false; var sweat = false; var tears = false; var zzz = false
    var stars = false; var hearts = false; var notes = false; var question = false; var exclaim = false
    var rot = 0f; var scale = 1f; var offX = 0f; var offY = 0f
    var squash = 1f    // 1 = normal, <1 squashed (landing), >1 stretched

    fun reset() {
        lhx = -21f; lhy = -30f; rhx = 21f; rhy = -30f
        lfx = -8f; lfy = 0f; rfx = 8f; rfy = 0f
        hipY = -30f; lean = 0f; headTilt = 0f; lookX = 0f; lookY = 0f
        eyes = 0; mouth = 0; mouthOpen = 0f
        blush = false; sweat = false; tears = false; zzz = false
        stars = false; hearts = false; notes = false; question = false; exclaim = false
        rot = 0f; scale = 1f; offX = 0f; offY = 0f; squash = 1f
    }
}

/**
 * A little toy robot drawn with shading, highlights and 2-bone limbs so it looks 3D.
 * It is a person-sized "man trapped inside the phone": it can knock on the glass, push it, peek out …
 */
class RobotView(ctx: Context) : View(ctx) {
    val pose = Pose()
    var time = 0f
    var unit = 1f              // pixels per robot unit
    var shadow = 1f            // 1 = on the floor, smaller when in the air
    var banner: String? = null
    val ripples = ArrayList<FloatArray>()   // x, y, age(0..1) in robot units

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.WHITE }
    private val tmp = FloatArray(4)

    private val bodyBase = 0xFF168AA6.toInt(); private val bodyLight = 0xFF7FE6FA.toInt(); private val bodyDark = 0xFF0B4A5E.toInt()
    private val headBase = 0xFF1E3F61.toInt(); private val headLight = 0xFF5C98C8.toInt()
    private val cyan = 0xFF35F2FF.toInt()

    // ------------------------------------------------------------------ helpers
    private fun sphere(c: Canvas, x: Float, y: Float, r: Float, base: Int, light: Int) {
        fill.shader = RadialGradient(x - r * 0.4f, y - r * 0.45f, r * 1.5f, light, base, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill)
        fill.shader = null
    }

    private fun capsule(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, w: Float) {
        line.color = bodyDark; line.strokeWidth = w + 1.2f; c.drawLine(x1, y1, x2, y2, line)
        line.color = bodyBase; line.strokeWidth = w; c.drawLine(x1, y1, x2, y2, line)
        line.color = bodyLight; line.alpha = 170; line.strokeWidth = w * 0.34f
        c.drawLine(x1 - w * 0.2f, y1 - w * 0.2f, x2 - w * 0.2f, y2 - w * 0.2f, line)
        line.alpha = 255
    }

    /** Two-bone IK. Result in tmp: elbow x,y then end x,y. The joint bends away from the body. */
    private fun ik(ox: Float, oy: Float, tx: Float, ty: Float, l1: Float, l2: Float, side: Float) {
        var dx = tx - ox; var dy = ty - oy
        var d = hypot(dx, dy)
        val maxD = l1 + l2 - 0.05f
        if (d > maxD) { dx *= maxD / d; dy *= maxD / d; d = maxD }
        if (d < 1f) { d = 1f }
        val a = (l1 * l1 - l2 * l2 + d * d) / (2 * d)
        val h = sqrt(max(0f, l1 * l1 - a * a))
        val mx = ox + dx * a / d; val my = oy + dy * a / d
        val px = -dy / d; val py = dx / d
        val e1x = mx + px * h; val e1y = my + py * h
        val e2x = mx - px * h; val e2y = my - py * h
        val useFirst = (e1x - ox) * side > (e2x - ox) * side
        tmp[0] = if (useFirst) e1x else e2x
        tmp[1] = if (useFirst) e1y else e2y
        tmp[2] = ox + dx; tmp[3] = oy + dy
    }

    // --------------------------------------------------------------------- draw
    override fun onDraw(c: Canvas) {
        val p = pose
        c.save()
        c.translate(width / 2f, height - 4f)
        c.scale(unit, unit)

        // shadow (shrinks when high up)
        fill.color = 0x55000000
        val sw = 22f * shadow.coerceIn(0.25f, 1f)
        c.drawOval(RectF(-sw, -3f, sw, 4f), fill)

        c.translate(p.offX, p.offY)
        c.rotate(p.rot, 0f, -45f)
        c.scale(p.scale, p.scale * p.squash, 0f, 0f)

        val hip = p.hipY
        val lr = p.lean * (PI.toFloat() / 180f)
        val cl = cos(lr); val sl = sin(lr)
        fun up(x: Float, y: Float): FloatArray {            // upper-body point, leaned about the hip
            val rx = x * cl - y * sl; val ry = x * sl + y * cl
            return floatArrayOf(rx, hip + ry)
        }

        // ---- legs (behind the body)
        for (side in listOf(-1f, 1f)) {
            val fx = if (side < 0) p.lfx else p.rfx
            val fy = if (side < 0) p.lfy else p.rfy
            ik(side * 8f, hip, fx, fy, 15f, 15f, side)
            val kx = tmp[0]; val ky = tmp[1]; val ex = tmp[2]; val ey = tmp[3]
            capsule(c, side * 8f, hip, kx, ky, 8f)
            capsule(c, kx, ky, ex, ey, 7.5f)
            sphere(c, kx, ky, 4.2f, bodyBase, bodyLight)
            // shoe
            fill.shader = RadialGradient(ex - 2f, ey - 3f, 9f, 0xFFB8F3FF.toInt(), 0xFF2A9DB8.toInt(), Shader.TileMode.CLAMP)
            c.drawOval(RectF(ex - 6.5f, ey - 3.5f, ex + 6.5f, ey + 2.5f), fill)
            fill.shader = null
        }

        // ---- torso
        c.save()
        c.rotate(p.lean, 0f, hip)
        val torso = RectF(-15f, hip - 31f, 15f, hip + 2f)
        fill.shader = RadialGradient(-6f, hip - 26f, 38f, bodyLight, bodyDark, Shader.TileMode.CLAMP)
        c.drawRoundRect(torso, 11f, 11f, fill)
        fill.shader = null
        fill.color = 0x33FFFFFF; c.drawRoundRect(RectF(-11f, hip - 28f, 2f, hip - 20f), 4f, 4f, fill)   // glossy highlight
        sphere(c, 0f, hip - 14f, 6.5f, 0xFF0B6E86.toInt(), cyan)                                        // chest light
        fill.color = Color.WHITE; fill.alpha = 200; c.drawCircle(-1.2f, hip - 15.5f, 1.6f, fill); fill.alpha = 255
        c.restore()

        // ---- arms
        for (side in listOf(-1f, 1f)) {
            val sh = up(side * 15f, -24f)
            val hx = if (side < 0) p.lhx else p.rhx
            val hy = if (side < 0) p.lhy else p.rhy
            ik(sh[0], sh[1], hx, hy, 14f, 13f, side)
            val ex = tmp[0]; val ey = tmp[1]; val tx = tmp[2]; val ty = tmp[3]
            sphere(c, sh[0], sh[1], 5f, bodyBase, bodyLight)
            capsule(c, sh[0], sh[1], ex, ey, 6.5f)
            capsule(c, ex, ey, tx, ty, 6f)
            sphere(c, ex, ey, 3.6f, bodyBase, bodyLight)
            sphere(c, tx, ty, 5f, 0xFF9BE7FF.toInt(), Color.WHITE)                                      // hand
        }

        // ---- head
        val neck = up(0f, -33f)
        c.save()
        c.translate(neck[0], neck[1])
        c.rotate(p.headTilt + p.lean * 0.4f, 0f, 0f)
        val hc = -17f                                                  // head centre (relative to neck)
        // antenna
        line.color = 0xFF8FB4C9.toInt(); line.strokeWidth = 1.6f
        c.drawLine(0f, hc - 16f, 0f, hc - 22f, line)
        val pulse = 0.7f + 0.3f * sin(time * 5f)
        fill.color = cyan; fill.alpha = (90 * pulse).toInt(); c.drawCircle(0f, hc - 24f, 5.5f, fill); fill.alpha = 255
        sphere(c, 0f, hc - 24f, 3f, 0xFF0FAFC4.toInt(), Color.WHITE)
        // ears
        fill.color = bodyBase; c.drawRoundRect(RectF(-21f, hc - 5f, -16f, hc + 6f), 2.5f, 2.5f, fill)
        c.drawRoundRect(RectF(16f, hc - 5f, 21f, hc + 6f), 2.5f, 2.5f, fill)
        // shell
        fill.shader = RadialGradient(-7f, hc - 9f, 30f, headLight, headBase, Shader.TileMode.CLAMP)
        c.drawCircle(0f, hc, 17.5f, fill)
        fill.shader = null
        line.color = cyan; line.alpha = 150; line.strokeWidth = 1.2f; c.drawCircle(0f, hc, 17.2f, line); line.alpha = 255
        // visor
        fill.color = 0xFF030A14.toInt()
        c.drawRoundRect(RectF(-13.5f, hc - 9.5f, 13.5f, hc + 10.5f), 9f, 9f, fill)
        fill.color = 0x22FFFFFF; c.drawRoundRect(RectF(-11f, hc - 8f, 4f, hc - 4.5f), 3f, 3f, fill)
        drawFace(c, p, hc)
        c.restore()

        // ---- extras (above the head etc.)
        drawExtras(c, p, neck[0], neck[1] + hc)

        // glass ripples (knocking / pushing)
        for (r in ripples) {
            val a = (1f - r[2]).coerceIn(0f, 1f)
            line.color = Color.WHITE; line.alpha = (150 * a).toInt(); line.strokeWidth = 1.4f
            c.drawCircle(r[0], r[1], 4f + r[2] * 22f, line)
            line.alpha = 255
        }
        c.restore()

        banner?.let {
            text.textSize = 26f; text.color = Color.WHITE
            c.drawText(it, width / 2f, 34f, text)
        }
    }

    private fun drawFace(c: Canvas, p: Pose, hc: Float) {
        val ex = 6.2f
        val ey = hc - 1.2f + p.lookY * 1.6f
        val lx = p.lookX * 2.2f
        line.color = cyan; line.strokeWidth = 2.1f
        for (side in listOf(-1f, 1f)) {
            val x = side * ex + lx
            when (p.eyes) {
                1 -> { line.strokeWidth = 2f; c.drawLine(x - 3f, ey + 0.5f, x + 3f, ey + 0.5f, line) }                  // closed
                2 -> { val r = RectF(x - 3.4f, ey - 1.5f, x + 3.4f, ey + 4.5f); c.drawArc(r, 200f, 140f, false, line) }  // happy ^
                3 -> { fill.color = cyan; c.drawOval(RectF(x - 2.6f, ey - 1f, x + 2.6f, ey + 5f), fill)                  // sad
                       line.strokeWidth = 1.8f; c.drawLine(x - side * 3.5f, ey - 5f, x + side * 3.5f, ey - 3f, line) }
                4 -> { line.strokeWidth = 1.7f; c.drawLine(x - 3f, ey - 2f, x + 3f, ey + 3f, line); c.drawLine(x - 3f, ey + 3f, x + 3f, ey - 2f, line) }
                5 -> { fill.color = cyan; fill.alpha = 70; c.drawCircle(x, ey + 1.5f, 6f, fill); fill.alpha = 255
                       fill.color = cyan; c.drawOval(RectF(x - 3.6f, ey - 3.5f, x + 3.6f, ey + 6.5f), fill)
                       fill.color = Color.WHITE; c.drawCircle(x - 1f, ey - 1f, 1.4f, fill) }
                6 -> { line.strokeWidth = 2.2f; c.drawLine(x - 3.2f, ey - 0.5f, x + 3.2f, ey + 1.3f, line) }
                else -> { fill.color = cyan; fill.alpha = 70; c.drawOval(RectF(x - 5f, ey - 4.5f, x + 5f, ey + 7f), fill); fill.alpha = 255
                          fill.color = cyan; c.drawOval(RectF(x - 3f, ey - 3f, x + 3f, ey + 5.5f), fill)
                          fill.color = Color.WHITE; c.drawCircle(x - 0.9f, ey - 0.8f, 1.3f, fill) }
            }
        }
        // mouth
        val my = hc + 6.3f
        line.color = cyan; line.strokeWidth = 1.9f
        when (p.mouth) {
            1 -> { val h = 1.5f + 5.5f * p.mouthOpen; fill.color = 0xFF06222B.toInt(); c.drawOval(RectF(-3.6f, my - h / 2, 3.6f, my + h / 2), fill)
                   line.strokeWidth = 1.3f; c.drawOval(RectF(-3.6f, my - h / 2, 3.6f, my + h / 2), line) }
            2 -> c.drawArc(RectF(-4.2f, my - 1f, 4.2f, my + 6f), 200f, 140f, false, line)
            3 -> c.drawLine(-3f, my + 1f, 3f, my + 1f, line)
            4 -> { fill.color = 0xFF06222B.toInt(); c.drawCircle(0f, my + 0.5f, 2.6f, fill); line.strokeWidth = 1.2f; c.drawCircle(0f, my + 0.5f, 2.6f, line) }
            5 -> { fill.color = 0xFF06222B.toInt(); c.drawArc(RectF(-5f, my - 4f, 5f, my + 5f), 0f, 180f, true, fill)
                   line.strokeWidth = 1.2f; c.drawArc(RectF(-5f, my - 4f, 5f, my + 5f), 0f, 180f, true, line) }
            else -> c.drawArc(RectF(-4.2f, my - 4.5f, 4.2f, my + 2.2f), 20f, 140f, false, line)
        }
        if (p.blush) { fill.color = 0x55FF7AA8; c.drawCircle(-11f, hc + 5f, 2.6f, fill); c.drawCircle(11f, hc + 5f, 2.6f, fill) }
    }

    private fun drawExtras(c: Canvas, p: Pose, hx: Float, hy: Float) {
        text.textSize = 13f
        if (p.zzz) {
            for (i in 0 until 3) {
                val k = (time * 0.7f + i * 0.33f) % 1f
                text.alpha = (255 * (1f - k)).toInt()
                text.textSize = 9f + i * 3f
                c.drawText("z", hx + 14f + k * 14f, hy - 22f - k * 20f, text)
            }
            text.alpha = 255
        }
        if (p.tears) {
            fill.color = 0xFF7FD3FF.toInt()
            for (side in listOf(-1f, 1f)) for (i in 0 until 2) {
                val k = (time * 1.3f + i * 0.5f + (if (side > 0) 0.2f else 0f)) % 1f
                c.drawCircle(hx + side * 6.5f, hy + 3f + k * 22f, 1.8f * (1f - k * 0.4f), fill)
            }
        }
        if (p.stars) {
            for (i in 0 until 3) {
                val a = time * 4f + i * 2.09f
                text.textSize = 11f; text.color = 0xFFFFE66B.toInt()
                c.drawText("★", hx + cos(a) * 17f, hy - 20f + sin(a) * 5f, text)
            }
            text.color = Color.WHITE
        }
        if (p.hearts) {
            text.color = 0xFFFF6B9A.toInt()
            for (i in 0 until 2) {
                val k = (time * 0.8f + i * 0.5f) % 1f
                text.alpha = (255 * (1f - k)).toInt(); text.textSize = 12f
                c.drawText("♥", hx + (if (i == 0) -10f else 10f), hy - 20f - k * 24f, text)
            }
            text.alpha = 255; text.color = Color.WHITE
        }
        if (p.notes) {
            text.color = 0xFFB57CFF.toInt()
            for (i in 0 until 2) {
                val k = (time * 0.9f + i * 0.5f) % 1f
                text.alpha = (255 * (1f - k)).toInt(); text.textSize = 13f
                c.drawText(if (i == 0) "♪" else "♫", hx + (if (i == 0) 14f else -14f), hy - 18f - k * 24f, text)
            }
            text.alpha = 255; text.color = Color.WHITE
        }
        if (p.sweat) { fill.color = 0xFF7FD3FF.toInt(); val k = (time * 1.1f) % 1f; c.drawCircle(hx + 14f, hy - 4f + k * 10f, 1.7f, fill) }
        if (p.question) { text.textSize = 16f; text.color = 0xFFFFE66B.toInt(); c.drawText("?", hx + 13f, hy - 20f, text); text.color = Color.WHITE }
        if (p.exclaim) { text.textSize = 16f; text.color = 0xFFFF7A6B.toInt(); c.drawText("!", hx + 13f, hy - 20f, text); text.color = Color.WHITE }
    }
}
