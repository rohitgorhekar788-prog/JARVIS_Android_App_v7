package com.rohit.jarvis

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val Cyan = Color(0xFF35F2FF)
private val Green = Color(0xFF3DFF9A)
private val Violet = Color(0xFFB57CFF)

/**
 * JARVIS cartoon robot. It blinks, looks around, tilts its head, its mouth follows every spoken word,
 * its face changes with the mood of the reply, and its hands gesture while it talks
 * (waves when you say "Hello Jarvis").
 */
@Composable
fun Avatar(state: JState, mood: Mood, size: Dp) {
    val wordTick by Bus.wordTick.collectAsState()
    val waveTick by Bus.waveTick.collectAsState()

    val inf = rememberInfiniteTransition(label = "avatar")
    val t by inf.animateFloat(0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "t")

    // blink
    var eyeOpenT by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2200, 5000))
            eyeOpenT = 0.06f; delay(120); eyeOpenT = 1f
        }
    }
    // lip-sync: every spoken word opens the mouth a random amount
    var mouthT by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(wordTick) {
        mouthT = 0.45f + Random.nextFloat() * 0.55f
        delay(120)
        mouthT = 0.08f
    }
    // wave hello
    var waving by remember { mutableStateOf(false) }
    LaunchedEffect(waveTick) {
        if (waveTick > 0) { waving = true; delay(2400); waving = false }
    }

    val speaking = state == JState.SPEAKING
    val tw = tween<Float>(280)

    val mouth by animateFloatAsState(if (speaking) mouthT else 0f, tween(80), label = "mouth")
    val eyeOpen by animateFloatAsState(if (state == JState.OFF) 0.06f else eyeOpenT, tween(60), label = "eye")
    val smile by animateFloatAsState(
        when {
            state == JState.THINKING -> -0.05f
            state == JState.LISTENING -> 0.25f
            speaking -> when (mood) { Mood.HAPPY -> 0.95f; Mood.SAD -> -0.8f; Mood.CURIOUS -> 0.1f; Mood.SURPRISED -> 0.3f; else -> 0.35f }
            else -> 0.4f
        }, tw, label = "smile")
    val eyeScale by animateFloatAsState(
        when {
            state == JState.LISTENING -> 1.18f
            speaking && mood == Mood.HAPPY -> 0.82f
            speaking && mood == Mood.SURPRISED -> 1.3f
            speaking && mood == Mood.SAD -> 0.9f
            else -> 1f
        }, tw, label = "eyeScale")
    val tilt by animateFloatAsState(
        when {
            state == JState.LISTENING -> -8f
            state == JState.THINKING -> 7f
            speaking && mood == Mood.CURIOUS -> 9f
            else -> 0f
        }, tw, label = "tilt")
    val browTilt by animateFloatAsState(if (speaking && mood == Mood.SAD) -1f else 0f, tw, label = "brow")
    val raiseL by animateFloatAsState(if (state == JState.LISTENING || (speaking && mood == Mood.SURPRISED)) 1f else 0f, tw, label = "rl")
    val raiseR by animateFloatAsState(
        if (state == JState.THINKING || state == JState.LISTENING || (speaking && (mood == Mood.CURIOUS || mood == Mood.SURPRISED))) 1f else 0f,
        tw, label = "rr")
    val lookX by animateFloatAsState(if (state == JState.THINKING) 0.7f else 0f, tw, label = "lx")
    val lookY by animateFloatAsState(if (state == JState.THINKING) -0.8f else 0f, tw, label = "ly")

    // arm poses: base angles (animated) + an oscillation on top
    val happyTalk = speaking && mood == Mood.HAPPY
    val rA1 by animateFloatAsState(when { waving -> 150f; state == JState.THINKING -> 155f; happyTalk -> 100f; speaking -> 45f; state == JState.LISTENING -> 30f; else -> 14f }, tw, label = "ra1")
    val rA2 by animateFloatAsState(when { waving -> 20f; state == JState.THINKING -> 125f; happyTalk -> 40f; speaking -> 75f; state == JState.LISTENING -> 50f; else -> 8f }, tw, label = "ra2")
    val lA1 by animateFloatAsState(when { happyTalk -> 100f; speaking -> 45f; state == JState.LISTENING -> 30f; else -> 14f }, tw, label = "la1")
    val lA2 by animateFloatAsState(when { happyTalk -> 40f; speaking -> 75f; state == JState.LISTENING -> 50f; else -> 8f }, tw, label = "la2")
    val amp by animateFloatAsState(if (waving || speaking) 1f else 0.12f, tw, label = "amp")

    val accent = when (state) {
        JState.LISTENING -> Green
        JState.THINKING -> Violet
        JState.OFF -> Color(0xFF45506B)
        else -> Cyan
    }

    Canvas(Modifier.size(size, size * 1.06f)) {
        val u = this.size.width / 300f
        val w = if (waving) 4f else 1f
        val s = sin(t * w); val c = cos(t * w)
        val bob = sin(t) * 2.2f * u

        translate(top = bob) {
            // ---- glow behind the character
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent), Offset(150 * u, 150 * u), 150 * u),
                150 * u, Offset(150 * u, 150 * u))

            // ---- arms (behind the body)
            val shoulderY = 226 * u
            val rOsc1 = if (waving) 4f * s else 20f * s
            val rOsc2 = if (waving) 34f * sin(t * 4) else 25f * c
            drawArm(Offset(212 * u, shoulderY), rA1 + amp * rOsc1, rA2 + amp * rOsc2, 1f, u)
            drawArm(Offset(88 * u, shoulderY), lA1 + amp * -20f * sin(t), lA2 + amp * -25f * cos(t), -1f, u)

            // ---- body
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF12879E), Color(0xFF0B3F55)), 200 * u, 310 * u),
                topLeft = Offset(98 * u, 205 * u), size = Size(104 * u, 98 * u), cornerRadius = CornerRadius(34 * u))
            drawCircle(accent.copy(alpha = 0.25f), 17 * u, Offset(150 * u, 250 * u))
            drawCircle(accent, 9 * u, Offset(150 * u, 250 * u))
            drawCircle(Color.White.copy(alpha = 0.8f), 3.5f * u, Offset(150 * u, 250 * u))
            drawRoundRect(Color(0xFF0B3F55), Offset(132 * u, 190 * u), Size(36 * u, 22 * u), CornerRadius(8 * u)) // neck

            // ---- head (tilts around the neck)
            rotate(tilt, Offset(150 * u, 200 * u)) {
                // antenna
                drawLine(Color(0xFF7FA9BF), Offset(150 * u, 52 * u), Offset(150 * u, 30 * u), strokeWidth = 5 * u, cap = StrokeCap.Round)
                val pulse = 0.75f + 0.25f * sin(t * 2)
                drawCircle(accent.copy(alpha = 0.3f * pulse), 13 * u, Offset(150 * u, 24 * u))
                drawCircle(accent, 7 * u, Offset(150 * u, 24 * u))

                // ears
                drawRoundRect(Color(0xFF0E7490), Offset(60 * u, 96 * u), Size(16 * u, 44 * u), CornerRadius(8 * u))
                drawRoundRect(Color(0xFF0E7490), Offset(224 * u, 96 * u), Size(16 * u, 44 * u), CornerRadius(8 * u))

                // head shell + face screen
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF1B3A57), Color(0xFF0D2237)), 50 * u, 190 * u),
                    Offset(70 * u, 50 * u), Size(160 * u, 142 * u), CornerRadius(52 * u))
                drawRoundRect(accent.copy(alpha = 0.55f), Offset(70 * u, 50 * u), Size(160 * u, 142 * u), CornerRadius(52 * u), style = Stroke(3 * u))
                drawRoundRect(Color(0xFF030A14), Offset(82 * u, 66 * u), Size(136 * u, 112 * u), CornerRadius(40 * u))

                // eyes
                val eyeY = 110 * u
                val lookOffX = lookX * 6 * u + sin(t) * 1.5f * u
                val lookOffY = lookY * 5 * u
                for (side in listOf(-1f, 1f)) {
                    val ex = 150 * u + side * 32 * u + lookOffX
                    val eh = 19 * u * eyeScale * eyeOpen
                    drawRoundRect(accent.copy(alpha = 0.22f), Offset(ex - 19 * u, eyeY + lookOffY - eh - 4 * u), Size(38 * u, 2 * eh + 8 * u), CornerRadius(19 * u))
                    drawRoundRect(accent, Offset(ex - 13 * u, eyeY + lookOffY - eh), Size(26 * u, 2 * eh), CornerRadius(13 * u))
                    if (eyeOpen > 0.5f) drawCircle(Color.White.copy(alpha = 0.85f), 3.5f * u, Offset(ex - 4 * u, eyeY + lookOffY - eh * 0.45f))
                    // eyebrows
                    val raise = (if (side < 0) raiseL else raiseR) * 9 * u
                    val by = eyeY - 34 * u - raise
                    val inner = browTilt * 7 * u
                    val innerX = ex - side * 14 * u
                    val outerX = ex + side * 14 * u
                    drawLine(accent.copy(alpha = 0.9f), Offset(innerX, by + inner), Offset(outerX, by - inner * 0.3f),
                        strokeWidth = 4.5f * u, cap = StrokeCap.Round)
                }

                // cheeks
                if (smile > 0.55f) {
                    drawCircle(Color(0xFFFF7AA8).copy(alpha = 0.28f), 9 * u, Offset(104 * u, 138 * u))
                    drawCircle(Color(0xFFFF7AA8).copy(alpha = 0.28f), 9 * u, Offset(196 * u, 138 * u))
                }

                // mouth
                val my = 148 * u
                if (mouth > 0.07f) {
                    val mh = (5 + 26 * mouth) * u
                    drawOval(Color(0xFF06222B), Offset(150 * u - 19 * u, my - mh / 2), Size(38 * u, mh))
                    drawOval(accent, Offset(150 * u - 19 * u, my - mh / 2), Size(38 * u, mh), style = Stroke(3.2f * u))
                } else {
                    val path = Path().apply {
                        moveTo(150 * u - 20 * u, my)
                        quadraticBezierTo(150 * u, my + smile * 22 * u, 150 * u + 20 * u, my)
                    }
                    drawPath(path, accent, style = Stroke(width = 4.5f * u, cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** Two-segment arm. angle 0 = hanging down, 90 = pointing sideways, 180 = straight up. */
private fun DrawScope.drawArm(shoulder: Offset, a1: Float, a2: Float, mirror: Float, u: Float) {
    val l1 = 46 * u
    val l2 = 44 * u
    val r1 = Math.toRadians(a1.toDouble())
    val r2 = Math.toRadians((a1 + a2).toDouble())
    val elbow = Offset(shoulder.x + (sin(r1) * l1 * mirror).toFloat(), shoulder.y + (cos(r1) * l1).toFloat())
    val hand = Offset(elbow.x + (sin(r2) * l2 * mirror).toFloat(), elbow.y + (cos(r2) * l2).toFloat())
    val col = Color(0xFF0E7490)
    drawLine(col, shoulder, elbow, strokeWidth = 16 * u, cap = StrokeCap.Round)
    drawLine(col, elbow, hand, strokeWidth = 14 * u, cap = StrokeCap.Round)
    drawCircle(Color(0xFF9BE7FF), 11 * u, hand)
    drawCircle(Color(0xFF35F2FF).copy(alpha = 0.35f), 15 * u, hand)
}
