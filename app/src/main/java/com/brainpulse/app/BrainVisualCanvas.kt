package com.brainpulse.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class BrainStageInfo(
    val stageIndex: Int, // 0..3
    val title: String,
    val subtitle: String,
    val accentColor: Color
)

fun getBrainStage(reelCount: Int, dailyLimit: Int): BrainStageInfo {
    val scale = if (dailyLimit > 0) dailyLimit.toFloat() else 100f
    val ratio = reelCount.toFloat() / scale
    return when {
        reelCount == 0 || ratio <= 0.45f -> BrainStageInfo(
            stageIndex = 0,
            title = "Clear",
            subtitle = "Well within your daily budget.",
            accentColor = Color(0xFF52B788) // muted sage green
        )
        ratio <= 0.85f -> BrainStageInfo(
            stageIndex = 1,
            title = "Moderate",
            subtitle = "Approaching your daily limit.",
            accentColor = Color(0xFFD4A359) // muted warm amber
        )
        ratio <= 1.25f -> BrainStageInfo(
            stageIndex = 2,
            title = "Elevated",
            subtitle = "Consider wrapping up your session.",
            accentColor = Color(0xFFD97B54) // muted copper
        )
        else -> BrainStageInfo(
            stageIndex = 3,
            title = "Overloaded",
            subtitle = "Far past your target for today.",
            accentColor = Color(0xFFD9625C) // muted terracotta red
        )
    }
}

@Composable
fun BrainHealthRingHero(
    reelCount: Int,
    dailyLimit: Int,
    brainHealth: Int,
    size: Dp = 236.dp
) {
    val stage = getBrainStage(reelCount, dailyLimit)
    val usedFraction = if (dailyLimit > 0) {
        (reelCount.toFloat() / dailyLimit.toFloat()).coerceIn(0f, 1f)
    } else {
        (1f - (brainHealth / 100f)).coerceIn(0f, 1f)
    }

    val animatedSweep by animateFloatAsState(
        targetValue = usedFraction * 260f,
        animationSpec = tween(420),
        label = "dialSweep"
    )

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val startDeg = 140f
            val maxSweep = 260f

            // Precision outer ticks (40 quiet ticks around the 260° arc)
            val tickOuterR = w * 0.485f
            val tickInnerR = w * 0.458f
            val totalTicks = 40
            val activeTicks = (usedFraction * totalTicks).toInt()
            for (i in 0..totalTicks) {
                val deg = startDeg + (maxSweep * i / totalTicks)
                val rad = deg * (PI / 180.0)
                val isMajor = i % 10 == 0
                val inner = if (isMajor) tickInnerR - 3.dp.toPx() else tickInnerR
                val p1 = Offset(cx + cos(rad).toFloat() * inner, cy + sin(rad).toFloat() * inner)
                val p2 = Offset(cx + cos(rad).toFloat() * tickOuterR, cy + sin(rad).toFloat() * tickOuterR)
                val tickColor = if (i <= activeTicks && reelCount > 0) {
                    stage.accentColor.copy(alpha = 0.85f)
                } else {
                    Color(0xFF282C36)
                }
                drawLine(
                    color = tickColor,
                    start = p1,
                    end = p2,
                    strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Main Hairline Arc Track
            val ringStroke = 8.dp.toPx()
            val ringRadius = w * 0.40f
            val arcTopLeft = Offset(cx - ringRadius, cy - ringRadius)
            val arcSize = Size(ringRadius * 2f, ringRadius * 2f)

            drawArc(
                color = Color(0xFF20232B),
                startAngle = startDeg,
                sweepAngle = maxSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            if (reelCount > 0) {
                drawArc(
                    color = stage.accentColor,
                    startAngle = startDeg,
                    sweepAngle = animatedSweep.coerceAtLeast(3f),
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                )
            }

            // Minimalist Architectural Brain Line Icon (upper inside dial)
            val by = cy - h * 0.16f
            val bs = w * 0.095f
            val brainStroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val brainInk = if (stage.stageIndex >= 3) stage.accentColor else Color(0xFFB5BBC7)

            val brainLeft = Path().apply {
                moveTo(cx - 1.5.dp.toPx(), by - bs * 0.75f)
                cubicTo(cx - bs * 0.7f, by - bs * 0.85f, cx - bs * 1.15f, by - bs * 0.35f, cx - bs * 0.92f, by + bs * 0.05f)
                cubicTo(cx - bs * 1.18f, by + bs * 0.32f, cx - bs * 0.95f, by + bs * 0.85f, cx - bs * 0.4f, by + bs * 0.78f)
                cubicTo(cx - bs * 0.25f, by + bs * 0.92f, cx - 1.5.dp.toPx(), by + bs * 0.85f, cx - 1.5.dp.toPx(), by + bs * 0.65f)
                close()
            }
            val brainRight = Path().apply {
                moveTo(cx + 1.5.dp.toPx(), by - bs * 0.75f)
                cubicTo(cx + bs * 0.7f, by - bs * 0.85f, cx + bs * 1.15f, by - bs * 0.35f, cx + bs * 0.92f, by + bs * 0.05f)
                cubicTo(cx + bs * 1.18f, by + bs * 0.32f, cx + bs * 0.95f, by + bs * 0.85f, cx + bs * 0.4f, by + bs * 0.78f)
                cubicTo(cx + bs * 0.25f, by + bs * 0.92f, cx + 1.5.dp.toPx(), by + bs * 0.85f, cx + 1.5.dp.toPx(), by + bs * 0.65f)
                close()
            }
            drawPath(brainLeft, color = brainInk, style = brainStroke)
            drawPath(brainRight, color = brainInk, style = brainStroke)

            // Subtle interior neural folds
            val fold = Path().apply {
                moveTo(cx - bs * 0.62f, by - bs * 0.12f)
                quadraticBezierTo(cx - bs * 0.35f, by - bs * 0.25f, cx - bs * 0.25f, by - bs * 0.02f)
                moveTo(cx + bs * 0.62f, by - bs * 0.12f)
                quadraticBezierTo(cx + bs * 0.35f, by - bs * 0.25f, cx + bs * 0.25f, by - bs * 0.02f)
            }
            drawPath(fold, color = brainInk.copy(alpha = 0.65f), style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round))

            // Subtle hairline fracture when over limit (editorial, understated)
            if (stage.stageIndex >= 2) {
                val crack = Path().apply {
                    moveTo(cx - bs * 0.48f, by - bs * 0.72f)
                    lineTo(cx - bs * 0.32f, by - bs * 0.28f)
                    lineTo(cx - bs * 0.50f, by + bs * 0.05f)
                    lineTo(cx - bs * 0.30f, by + bs * 0.45f)
                }
                drawPath(crack, color = stage.accentColor, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter))
            }
        }

        // Clean Central Typography (Large Tabular Count)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.Center)
        ) {
            Spacer(modifier = Modifier.height(34.dp))
            Text(
                text = "$reelCount",
                style = TextStyle(
                    fontSize = 52.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF2F3F5),
                    letterSpacing = (-1.8).sp,
                    fontFeatureSettings = "tnum"
                )
            )
            Text(
                text = if (dailyLimit > 0) "of $dailyLimit daily limit" else "videos today",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Normal,
                color = Color(0xFF9399A6)
            )
        }
    }
}
