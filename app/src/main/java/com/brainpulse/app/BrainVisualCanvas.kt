package com.brainpulse.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.ui.graphics.Brush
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
import kotlin.math.cos
import kotlin.math.sin

data class BrainStageInfo(
    val stageIndex: Int, // 0..4
    val title: String,
    val subtitle: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val auraColor: Color
)

fun getBrainStage(reelCount: Int, dailyLimit: Int): BrainStageInfo {
    val scale = if (dailyLimit > 0) dailyLimit.toFloat() else 100f
    val ratio = reelCount.toFloat() / scale
    return when {
        reelCount == 0 || ratio <= 0.35f -> BrainStageInfo(
            stageIndex = 0,
            title = "Peak Brain",
            subtitle = "Sharp, focused & dopamine-balanced",
            primaryColor = Color(0xFFFF66A3),
            secondaryColor = Color(0xFFF43F8E),
            auraColor = Color(0xFF38BDF8)
        )
        ratio <= 0.70f -> BrainStageInfo(
            stageIndex = 1,
            title = "Warming Up",
            subtitle = "Attention is starting to drift",
            primaryColor = Color(0xFFFB7185),
            secondaryColor = Color(0xFFE11D48),
            auraColor = Color(0xFFF59E0B)
        )
        ratio <= 1.05f -> BrainStageInfo(
            stageIndex = 2,
            title = "Cracking",
            subtitle = "Micro-fatigue hitting your focus",
            primaryColor = Color(0xFFF59E0B),
            secondaryColor = Color(0xFFB45309),
            auraColor = Color(0xFFFB923C)
        )
        ratio <= 1.65f -> BrainStageInfo(
            stageIndex = 3,
            title = "Overheated",
            subtitle = "Heavy doomscroll mode — stop now!",
            primaryColor = Color(0xFFEF4444),
            secondaryColor = Color(0xFF7F1D1D),
            auraColor = Color(0xFFEF4444)
        )
        else -> BrainStageInfo(
            stageIndex = 4,
            title = "Brain Fried",
            subtitle = "Attention shattered — take a real break",
            primaryColor = Color(0xFF64748B),
            secondaryColor = Color(0xFF334155),
            auraColor = Color(0xFFEF4444)
        )
    }
}

@Composable
fun BrainHealthRingHero(
    reelCount: Int,
    dailyLimit: Int,
    brainHealth: Int,
    size: Dp = 248.dp
) {
    val stage = getBrainStage(reelCount, dailyLimit)
    val healthFraction = (brainHealth / 100f).coerceIn(0f, 1f)
    val animatedSweep by animateFloatAsState(
        targetValue = healthFraction * 360f,
        animationSpec = tween(600),
        label = "healthSweep"
    )

    val infinite = rememberInfiniteTransition(label = "brainAnim")
    val pulse by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "brainPulse"
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 6.28318f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "particlePhase"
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

            // Outer ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(stage.auraColor.copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = w * 0.52f * pulse
                ),
                radius = w * 0.52f * pulse,
                center = Offset(cx, cy)
            )

            // Circular Ring Track
            val ringStroke = 13.dp.toPx()
            val inset = ringStroke / 2f + 4.dp.toPx()
            val arcSize = Size(w - inset * 2f, h - inset * 2f)
            val topLeft = Offset(inset, inset)

            drawArc(
                color = Color(0xFF1A2033),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            // Health Progress Arc
            val ringBrush = Brush.sweepGradient(
                colors = listOf(stage.primaryColor, stage.auraColor, stage.primaryColor)
            )
            drawArc(
                brush = ringBrush,
                startAngle = -90f,
                sweepAngle = animatedSweep.coerceAtLeast(4f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            // Draw the Illustrated Vector Brain centered slightly above the count text
            val brainCenterY = cy - h * 0.08f
            val br = w * 0.20f * (if (stage.stageIndex == 4) 0.94f else pulse)
            val splitGap = if (stage.stageIndex == 4) br * 0.18f else br * 0.03f

            // Left Hemisphere Path
            val leftPath = Path().apply {
                val lx = cx - splitGap
                moveTo(lx, brainCenterY - br * 0.92f)
                cubicTo(
                    lx - br * 0.65f, brainCenterY - br * 1.02f,
                    lx - br * 1.15f, brainCenterY - br * 0.55f,
                    lx - br * 1.02f, brainCenterY - br * 0.08f
                )
                cubicTo(
                    lx - br * 1.28f, brainCenterY + br * 0.16f,
                    lx - br * 1.12f, brainCenterY + br * 0.72f,
                    lx - br * 0.64f, brainCenterY + br * 0.78f
                )
                cubicTo(
                    lx - br * 0.42f, brainCenterY + br * 1.02f,
                    lx - br * 0.08f, brainCenterY + br * 0.95f,
                    lx, brainCenterY + br * 0.74f
                )
                close()
            }

            // Right Hemisphere Path
            val rightPath = Path().apply {
                val rx = cx + splitGap
                moveTo(rx, brainCenterY - br * 0.92f)
                cubicTo(
                    rx + br * 0.65f, brainCenterY - br * 1.02f,
                    rx + br * 1.15f, brainCenterY - br * 0.55f,
                    rx + br * 1.02f, brainCenterY - br * 0.08f
                )
                cubicTo(
                    rx + br * 1.28f, brainCenterY + br * 0.16f,
                    rx + br * 1.12f, brainCenterY + br * 0.72f,
                    rx + br * 0.64f, brainCenterY + br * 0.78f
                )
                cubicTo(
                    rx + br * 0.42f, brainCenterY + br * 1.02f,
                    rx + br * 0.08f, brainCenterY + br * 0.95f,
                    rx, brainCenterY + br * 0.74f
                )
                close()
            }

            val brainBrush = Brush.verticalGradient(
                colors = listOf(stage.primaryColor, stage.secondaryColor),
                startY = brainCenterY - br,
                endY = brainCenterY + br
            )

            drawPath(leftPath, brush = brainBrush)
            drawPath(rightPath, brush = brainBrush)

            // Glossy Highlight Curves (Sulci / Gyri)
            val foldColor = Color.White.copy(alpha = if (stage.stageIndex >= 4) 0.18f else 0.45f)
            val foldStroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

            val folds = Path().apply {
                // Left upper & lower folds
                moveTo(cx - br * 0.72f, brainCenterY - br * 0.36f)
                quadraticBezierTo(cx - br * 0.45f, brainCenterY - br * 0.52f, cx - br * 0.28f, brainCenterY - br * 0.30f)
                moveTo(cx - br * 0.78f, brainCenterY + br * 0.24f)
                quadraticBezierTo(cx - br * 0.48f, brainCenterY + br * 0.08f, cx - br * 0.26f, brainCenterY + br * 0.32f)
                // Right upper & lower folds
                moveTo(cx + br * 0.72f, brainCenterY - br * 0.36f)
                quadraticBezierTo(cx + br * 0.45f, brainCenterY - br * 0.52f, cx + br * 0.28f, brainCenterY - br * 0.30f)
                moveTo(cx + br * 0.78f, brainCenterY + br * 0.24f)
                quadraticBezierTo(cx + br * 0.48f, brainCenterY + br * 0.08f, cx + br * 0.26f, brainCenterY + br * 0.32f)
            }
            drawPath(folds, color = foldColor, style = foldStroke)

            // Cute Expressive Eyes (change with Brain Stage!)
            val eyeY = brainCenterY + br * 0.04f
            val eyeSep = br * 0.34f
            val eyeR = br * 0.11f

            when (stage.stageIndex) {
                0 -> {
                    // Bright happy eyes with white shine
                    drawCircle(Color(0xFF0A0C16), eyeR, Offset(cx - eyeSep, eyeY))
                    drawCircle(Color(0xFF0A0C16), eyeR, Offset(cx + eyeSep, eyeY))
                    drawCircle(Color.White, eyeR * 0.38f, Offset(cx - eyeSep - eyeR * 0.25f, eyeY - eyeR * 0.28f))
                    drawCircle(Color.White, eyeR * 0.38f, Offset(cx + eyeSep - eyeR * 0.25f, eyeY - eyeR * 0.28f))
                }
                1 -> {
                    // Slightly half-lidded eyes
                    drawCircle(Color(0xFF0A0C16), eyeR, Offset(cx - eyeSep, eyeY))
                    drawCircle(Color(0xFF0A0C16), eyeR, Offset(cx + eyeSep, eyeY))
                    drawLine(stage.primaryColor, Offset(cx - eyeSep - eyeR, eyeY - eyeR * 0.45f), Offset(cx - eyeSep + eyeR, eyeY - eyeR * 0.45f), strokeWidth = 3.dp.toPx())
                    drawLine(stage.primaryColor, Offset(cx + eyeSep - eyeR, eyeY - eyeR * 0.45f), Offset(cx + eyeSep + eyeR, eyeY - eyeR * 0.45f), strokeWidth = 3.dp.toPx())
                }
                2, 3 -> {
                    // Worried / Stressed eyes
                    drawCircle(Color(0xFF0A0C16), eyeR * 1.05f, Offset(cx - eyeSep, eyeY))
                    drawCircle(Color(0xFF0A0C16), eyeR * 1.05f, Offset(cx + eyeSep, eyeY))
                    drawLine(Color(0xFF0A0C16), Offset(cx - eyeSep - eyeR, eyeY - eyeR * 1.3f), Offset(cx - eyeSep + eyeR, eyeY - eyeR * 0.8f), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color(0xFF0A0C16), Offset(cx + eyeSep + eyeR, eyeY - eyeR * 1.3f), Offset(cx + eyeSep - eyeR, eyeY - eyeR * 0.8f), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                }
                else -> {
                    // Fried X-eyes
                    val xSize = eyeR * 0.95f
                    val xStroke = 2.6.dp.toPx()
                    drawLine(Color(0xFF0A0C16), Offset(cx - eyeSep - xSize, eyeY - xSize), Offset(cx - eyeSep + xSize, eyeY + xSize), strokeWidth = xStroke, cap = StrokeCap.Round)
                    drawLine(Color(0xFF0A0C16), Offset(cx - eyeSep + xSize, eyeY - xSize), Offset(cx - eyeSep - xSize, eyeY + xSize), strokeWidth = xStroke, cap = StrokeCap.Round)
                    drawLine(Color(0xFF0A0C16), Offset(cx + eyeSep - xSize, eyeY - xSize), Offset(cx + eyeSep + xSize, eyeY + xSize), strokeWidth = xStroke, cap = StrokeCap.Round)
                    drawLine(Color(0xFF0A0C16), Offset(cx + eyeSep + xSize, eyeY - xSize), Offset(cx + eyeSep - xSize, eyeY + xSize), strokeWidth = xStroke, cap = StrokeCap.Round)
                }
            }

            // Cracks (Stage 2+)
            if (stage.stageIndex >= 2) {
                val crackColor = if (stage.stageIndex >= 3) Color(0xFFFFD166) else Color(0xFF18101C)
                val crackPath = Path().apply {
                    moveTo(cx - br * 0.55f, brainCenterY - br * 0.88f)
                    lineTo(cx - br * 0.42f, brainCenterY - br * 0.55f)
                    lineTo(cx - br * 0.62f, brainCenterY - br * 0.32f)
                    lineTo(cx - br * 0.45f, brainCenterY - br * 0.12f)
                }
                drawPath(crackPath, color = crackColor, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter))
            }
            if (stage.stageIndex >= 3) {
                val crack2 = Path().apply {
                    moveTo(cx + br * 0.62f, brainCenterY - br * 0.78f)
                    lineTo(cx + br * 0.45f, brainCenterY - br * 0.45f)
                    lineTo(cx + br * 0.68f, brainCenterY - br * 0.22f)
                    lineTo(cx + br * 0.52f, brainCenterY + br * 0.10f)
                }
                drawPath(crack2, color = Color(0xFFFF6B6B), style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
            }

            // Animated Orbiting Synapses (Healthy) OR Rising Smoke Wisps (Overheated/Fried)
            if (stage.stageIndex <= 1) {
                for (i in 0 until 4) {
                    val angle = particlePhase + i * 1.5708f
                    val px = cx + cos(angle) * (br * 1.42f)
                    val py = brainCenterY + sin(angle) * (br * 1.15f)
                    drawCircle(color = stage.auraColor.copy(alpha = 0.85f), radius = 3.dp.toPx(), center = Offset(px, py))
                }
            } else if (stage.stageIndex >= 3) {
                for (i in 0 until 3) {
                    val offsetT = ((particlePhase / 6.28318f) + i * 0.33f) % 1f
                    val sx = cx + (i - 1) * br * 0.55f + sin(offsetT * 6.28f) * 5.dp.toPx()
                    val sy = brainCenterY - br * 0.95f - offsetT * br * 0.65f
                    drawCircle(
                        color = Color(0xFF94A3B8).copy(alpha = (1f - offsetT) * 0.45f),
                        radius = (3.5f + offsetT * 5f).dp.toPx(),
                        center = Offset(sx, sy)
                    )
                }
            }
        }

        // Reel Count Inside the Ring (Bottom half of the Ring, just like BrainPal!)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Text(
                text = "$reelCount",
                style = TextStyle(
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFFF8FAFC),
                    fontFeatureSettings = "tnum"
                )
            )
            Text(
                text = if (dailyLimit > 0) "OF $dailyLimit REELS" else "REELS TODAY",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = stage.primaryColor,
                letterSpacing = 1.2.sp
            )
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}
