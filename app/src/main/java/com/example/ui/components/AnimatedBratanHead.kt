package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.BanterLevel
import com.example.model.LiveCallPhase
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AnimatedBratanHead(
    mouthOpenness: Float,
    micAmplitude: Float,
    phase: LiveCallPhase,
    banterLevel: BanterLevel,
    onTapHead: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Smooth 60fps interpolation of live audio amplitude for fluid lip-sync
    val smoothMouth by animateFloatAsState(
        targetValue = mouthOpenness.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "mouth_openness",
    )
    val smoothMic by animateFloatAsState(
        targetValue = micAmplitude.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f),
        label = "mic_amplitude",
    )

    val infinite = rememberInfiniteTransition(label = "head_idle")
    val breathPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "breath",
    )
    val spinAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "thinking_spin",
    )
    val syllablePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "syllable_mod",
    )

    // Natural eye blinking cycle
    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay((2700L..4300L).random())
            isBlinking = true
            delay(130L)
            isBlinking = false
        }
    }

    val flameColor = MaterialTheme.colorScheme.primary
    val mintColor = MaterialTheme.colorScheme.secondary
    val amberColor = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant
    val bgObsidian = MaterialTheme.colorScheme.background

    val activeAuraColor = when (phase) {
        LiveCallPhase.SPEAKING -> flameColor
        LiveCallPhase.LISTENING -> mintColor
        LiveCallPhase.CONNECTING, LiveCallPhase.THINKING -> amberColor
        LiveCallPhase.ERROR -> MaterialTheme.colorScheme.error
        LiveCallPhase.IDLE -> when (banterLevel) {
            BanterLevel.CHILL -> mintColor
            BanterLevel.STREET -> flameColor
            BanterLevel.SAVAGE -> amberColor
        }
    }

    val energyLevel = when (phase) {
        LiveCallPhase.SPEAKING -> smoothMouth
        LiveCallPhase.LISTENING -> smoothMic
        LiveCallPhase.CONNECTING, LiveCallPhase.THINKING -> 0.45f
        else -> 0.08f
    }

    Box(
        modifier = modifier
            .size(300.dp)
            .semantics {
                contentDescription = "Bratan jonli animatsiyali bosh"
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onTapHead,
            )
            .testTag("animated_bratan_head"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val baseRadius = size.minDimension * 0.34f

            // 1. Reactive radial glow behind the head
            val glowRadius = baseRadius * (1.45f + energyLevel * 0.42f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        activeAuraColor.copy(alpha = 0.28f + energyLevel * 0.25f),
                        activeAuraColor.copy(alpha = 0.07f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = glowRadius,
                ),
                radius = glowRadius,
                center = Offset(cx, cy),
            )

            // 2. Outer concentric pulsing sound rings
            for (ring in 1..3) {
                val ringScale = 1.05f + ring * 0.12f + energyLevel * (0.06f * ring) + sin(breathPhase + ring) * 0.015f
                drawCircle(
                    color = activeAuraColor.copy(alpha = (0.36f - ring * 0.09f) * (0.4f + energyLevel)),
                    radius = baseRadius * ringScale,
                    center = Offset(cx, cy),
                    style = Stroke(width = (3.5f - ring * 0.7f).dp.toPx()),
                )
            }

            // 3. Thinking / Connecting rotating neon arc
            if (phase == LiveCallPhase.CONNECTING || phase == LiveCallPhase.THINKING) {
                rotate(degrees = spinAngle, pivot = Offset(cx, cy)) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(Color.Transparent, amberColor, flameColor, Color.Transparent),
                            center = Offset(cx, cy),
                        ),
                        startAngle = 0f,
                        sweepAngle = 220f,
                        useCenter = false,
                        topLeft = Offset(cx - baseRadius * 1.16f, cy - baseRadius * 1.16f),
                        size = Size(baseRadius * 2.32f, baseRadius * 2.32f),
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            // 4. Radial equalizer bars along lower arc
            drawEqualizerArc(
                cx = cx,
                cy = cy,
                radius = baseRadius * 1.18f,
                energy = energyLevel,
                phaseOffset = syllablePhase,
                color = activeAuraColor,
            )

            // Dynamic head bob & subtle playful tilt
            val bobY = sin(breathPhase) * 3.dp.toPx() - (smoothMouth * 4.dp.toPx())
            val headTilt = when (phase) {
                LiveCallPhase.SPEAKING -> sin(syllablePhase * 0.5f) * (2.5f + smoothMouth * 3.5f)
                LiveCallPhase.LISTENING -> sin(breathPhase) * 1.8f
                else -> sin(breathPhase) * 1.2f
            }

            rotate(degrees = headTilt, pivot = Offset(cx, cy + bobY)) {
                val headCy = cy + bobY
                val jawDrop = smoothMouth * (baseRadius * 0.16f)

                // 5. Hoodie / Jacket shoulders silhouette
                val shoulderPath = Path().apply {
                    moveTo(cx - baseRadius * 0.92f, headCy + baseRadius * 1.18f)
                    quadraticTo(
                        cx - baseRadius * 0.72f,
                        headCy + baseRadius * 0.72f,
                        cx - baseRadius * 0.34f,
                        headCy + baseRadius * 0.66f,
                    )
                    lineTo(cx + baseRadius * 0.34f, headCy + baseRadius * 0.66f)
                    quadraticTo(
                        cx + baseRadius * 0.72f,
                        headCy + baseRadius * 0.72f,
                        cx + baseRadius * 0.92f,
                        headCy + baseRadius * 1.18f,
                    )
                    close()
                }
                drawPath(
                    path = shoulderPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF232A38), bgObsidian),
                        startY = headCy + baseRadius * 0.65f,
                        endY = headCy + baseRadius * 1.2f,
                    ),
                )
                drawPath(
                    path = shoulderPath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(mintColor.copy(alpha = 0.6f), Color.Transparent, flameColor.copy(alpha = 0.7f)),
                    ),
                    style = Stroke(width = 2.dp.toPx()),
                )

                // Neck
                drawRoundRect(
                    color = Color(0xFFA96E4B),
                    topLeft = Offset(cx - baseRadius * 0.22f, headCy + baseRadius * 0.42f),
                    size = Size(baseRadius * 0.44f, baseRadius * 0.34f),
                    cornerRadius = CornerRadius(14.dp.toPx()),
                )

                // Ears
                val earRadius = baseRadius * 0.16f
                drawCircle(
                    color = Color(0xFFB57650),
                    radius = earRadius,
                    center = Offset(cx - baseRadius * 0.68f, headCy + baseRadius * 0.04f),
                )
                drawCircle(
                    color = Color(0xFFB57650),
                    radius = earRadius,
                    center = Offset(cx + baseRadius * 0.68f, headCy + baseRadius * 0.04f),
                )

                // 6. Sculpted Face + Articulated Jaw Path
                val facePath = Path().apply {
                    moveTo(cx - baseRadius * 0.66f, headCy - baseRadius * 0.22f)
                    // Top cranium
                    cubicTo(
                        cx - baseRadius * 0.66f,
                        headCy - baseRadius * 0.88f,
                        cx + baseRadius * 0.66f,
                        headCy - baseRadius * 0.88f,
                        cx + baseRadius * 0.66f,
                        headCy - baseRadius * 0.22f,
                    )
                    // Right cheek down to articulated jaw
                    cubicTo(
                        cx + baseRadius * 0.66f,
                        headCy + baseRadius * 0.24f,
                        cx + baseRadius * 0.48f,
                        headCy + baseRadius * 0.56f + jawDrop * 0.7f,
                        cx,
                        headCy + baseRadius * 0.62f + jawDrop,
                    )
                    // Chin & left cheek back up
                    cubicTo(
                        cx - baseRadius * 0.48f,
                        headCy + baseRadius * 0.56f + jawDrop * 0.7f,
                        cx - baseRadius * 0.66f,
                        headCy + baseRadius * 0.24f,
                        cx - baseRadius * 0.66f,
                        headCy - baseRadius * 0.22f,
                    )
                    close()
                }
                drawPath(
                    path = facePath,
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFE6A57E), Color(0xFFC9855E), Color(0xFF9E5F3D)),
                        center = Offset(cx - baseRadius * 0.1f, headCy - baseRadius * 0.1f),
                        radius = baseRadius * 0.95f,
                    ),
                )
                // Warm + Mint Rim Light on face outline
                drawPath(
                    path = facePath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(mintColor.copy(alpha = 0.75f), Color.Transparent, flameColor.copy(alpha = 0.85f)),
                    ),
                    style = Stroke(width = 2.5.dp.toPx()),
                )

                // 7. Stylish Urban Hair + Backwards Street Cap
                drawHairAndCap(
                    cx = cx,
                    headCy = headCy,
                    r = baseRadius,
                    accentColor = flameColor,
                )

                // 8. Expressive Eyebrows (animated by speech & banter level)
                val browLift = smoothMouth * baseRadius * 0.06f
                val browY = headCy - baseRadius * 0.24f - browLift
                val leftBrowTilt = when (banterLevel) {
                    BanterLevel.CHILL -> 0.02f
                    BanterLevel.STREET -> -0.05f
                    BanterLevel.SAVAGE -> 0.07f
                }
                val rightBrowTilt = when (banterLevel) {
                    BanterLevel.CHILL -> -0.02f
                    BanterLevel.STREET -> -0.08f // cocky raised eyebrow!
                    BanterLevel.SAVAGE -> -0.10f
                }

                // Left eyebrow
                drawLine(
                    color = Color(0xFF1A1D26),
                    start = Offset(cx - baseRadius * 0.42f, browY + baseRadius * leftBrowTilt),
                    end = Offset(cx - baseRadius * 0.14f, browY - baseRadius * leftBrowTilt),
                    strokeWidth = 5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                // Right eyebrow
                drawLine(
                    color = Color(0xFF1A1D26),
                    start = Offset(cx + baseRadius * 0.14f, browY),
                    end = Offset(cx + baseRadius * 0.43f, browY + baseRadius * rightBrowTilt),
                    strokeWidth = 5.dp.toPx(),
                    cap = StrokeCap.Round,
                )

                // 9. Blinking Eyes + Cool Street Sunglasses
                val eyeY = headCy - baseRadius * 0.08f
                val eyeOffsetX = baseRadius * 0.27f
                if (isBlinking) {
                    drawLine(
                        color = Color(0xFF1B1F29),
                        start = Offset(cx - eyeOffsetX - baseRadius * 0.1f, eyeY),
                        end = Offset(cx - eyeOffsetX + baseRadius * 0.1f, eyeY),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color(0xFF1B1F29),
                        start = Offset(cx + eyeOffsetX - baseRadius * 0.1f, eyeY),
                        end = Offset(cx + eyeOffsetX + baseRadius * 0.1f, eyeY),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                } else {
                    // Whites
                    drawOval(
                        color = Color.White,
                        topLeft = Offset(cx - eyeOffsetX - baseRadius * 0.10f, eyeY - baseRadius * 0.07f),
                        size = Size(baseRadius * 0.20f, baseRadius * 0.14f),
                    )
                    drawOval(
                        color = Color.White,
                        topLeft = Offset(cx + eyeOffsetX - baseRadius * 0.10f, eyeY - baseRadius * 0.07f),
                        size = Size(baseRadius * 0.20f, baseRadius * 0.14f),
                    )
                    // Pupils (subtle glance when thinking)
                    val lookShiftX = if (phase == LiveCallPhase.THINKING) sin(spinAngle * PI / 180.0).toFloat() * 3.dp.toPx() else 0f
                    drawCircle(
                        color = Color(0xFF151922),
                        radius = baseRadius * 0.055f,
                        center = Offset(cx - eyeOffsetX + lookShiftX, eyeY),
                    )
                    drawCircle(
                        color = Color(0xFF151922),
                        radius = baseRadius * 0.055f,
                        center = Offset(cx + eyeOffsetX + lookShiftX, eyeY),
                    )
                    // Eye sparkles
                    drawCircle(
                        color = Color.White,
                        radius = baseRadius * 0.018f,
                        center = Offset(cx - eyeOffsetX + lookShiftX - 2.dp.toPx(), eyeY - 2.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = baseRadius * 0.018f,
                        center = Offset(cx + eyeOffsetX + lookShiftX - 2.dp.toPx(), eyeY - 2.dp.toPx()),
                    )
                }

                // Translucent stylish pushed-down street shades so eyes remain expressive!
                drawSunglasses(
                    cx = cx,
                    glassesY = eyeY + baseRadius * 0.03f,
                    r = baseRadius,
                    frameColor = Color(0xFF12151D),
                    accentColor = surfaceColor,
                )

                // 10. Sculpted Nose
                val nosePath = Path().apply {
                    moveTo(cx, headCy - baseRadius * 0.02f)
                    quadraticTo(
                        cx + baseRadius * 0.07f,
                        headCy + baseRadius * 0.13f,
                        cx - baseRadius * 0.03f,
                        headCy + baseRadius * 0.16f,
                    )
                }
                drawPath(
                    path = nosePath,
                    color = Color(0xFF8C4E30),
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                )

                // 11. REAL-TIME LIP-SYNC MOUTH ("Og'zi qimirlab tursin!")
                drawTalkingMouth(
                    cx = cx,
                    mouthCy = headCy + baseRadius * 0.34f + jawDrop * 0.35f,
                    r = baseRadius,
                    openness = smoothMouth,
                    syllableMod = sin(syllablePhase),
                    banterLevel = banterLevel,
                )
            }
        }
    }
}

private fun DrawScope.drawHairAndCap(
    cx: Float,
    headCy: Float,
    r: Float,
    accentColor: Color,
) {
    // Hair swoop at forehead
    val hairPath = Path().apply {
        moveTo(cx - r * 0.65f, headCy - r * 0.24f)
        quadraticTo(cx - r * 0.62f, headCy - r * 0.68f, cx - r * 0.15f, headCy - r * 0.72f)
        quadraticTo(cx + r * 0.28f, headCy - r * 0.74f, cx + r * 0.65f, headCy - r * 0.26f)
        quadraticTo(cx + r * 0.25f, headCy - r * 0.44f, cx - r * 0.15f, headCy - r * 0.40f)
        quadraticTo(cx - r * 0.42f, headCy - r * 0.44f, cx - r * 0.65f, headCy - r * 0.24f)
        close()
    }
    drawPath(path = hairPath, color = Color(0xFF181C26))

    // Cool urban backwards cap crown
    val capPath = Path().apply {
        moveTo(cx - r * 0.69f, headCy - r * 0.36f)
        cubicTo(
            cx - r * 0.66f,
            headCy - r * 1.04f,
            cx + r * 0.66f,
            headCy - r * 1.04f,
            cx + r * 0.69f,
            headCy - r * 0.36f,
        )
        quadraticTo(cx, headCy - r * 0.50f, cx - r * 0.69f, headCy - r * 0.36f)
        close()
    }
    drawPath(
        path = capPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF283144), Color(0xFF131722)),
            startY = headCy - r * 1.05f,
            endY = headCy - r * 0.35f,
        ),
    )

    // Backwards cap brim sticking slightly out on the left
    val brimPath = Path().apply {
        moveTo(cx - r * 0.58f, headCy - r * 0.46f)
        quadraticTo(cx - r * 0.96f, headCy - r * 0.44f, cx - r * 0.90f, headCy - r * 0.30f)
        quadraticTo(cx - r * 0.70f, headCy - r * 0.32f, cx - r * 0.56f, headCy - r * 0.35f)
        close()
    }
    drawPath(path = brimPath, color = accentColor)

    // Glowing lightning bolt emblem on cap front
    val boltPath = Path().apply {
        moveTo(cx + r * 0.04f, headCy - r * 0.80f)
        lineTo(cx - r * 0.07f, headCy - r * 0.62f)
        lineTo(cx + r * 0.02f, headCy - r * 0.62f)
        lineTo(cx - r * 0.05f, headCy - r * 0.47f)
        lineTo(cx + r * 0.11f, headCy - r * 0.66f)
        lineTo(cx + r * 0.01f, headCy - r * 0.66f)
        close()
    }
    drawPath(path = boltPath, color = accentColor)
}

private fun DrawScope.drawSunglasses(
    cx: Float,
    glassesY: Float,
    r: Float,
    frameColor: Color,
    accentColor: Color,
) {
    val lensW = r * 0.40f
    val lensH = r * 0.22f
    val gap = r * 0.10f

    val leftLensRect = Rect(
        left = cx - gap * 0.5f - lensW,
        top = glassesY - lensH * 0.4f,
        right = cx - gap * 0.5f,
        bottom = glassesY + lensH * 0.6f,
    )
    val rightLensRect = Rect(
        left = cx + gap * 0.5f,
        top = glassesY - lensH * 0.4f,
        right = cx + gap * 0.5f + lensW,
        bottom = glassesY + lensH * 0.6f,
    )

    // Translucent dark tint lenses
    drawRoundRect(
        color = frameColor.copy(alpha = 0.52f),
        topLeft = leftLensRect.topLeft,
        size = leftLensRect.size,
        cornerRadius = CornerRadius(8.dp.toPx()),
    )
    drawRoundRect(
        color = frameColor.copy(alpha = 0.52f),
        topLeft = rightLensRect.topLeft,
        size = rightLensRect.size,
        cornerRadius = CornerRadius(8.dp.toPx()),
    )

    // Frame rims + bridge
    drawRoundRect(
        color = frameColor,
        topLeft = leftLensRect.topLeft,
        size = leftLensRect.size,
        cornerRadius = CornerRadius(8.dp.toPx()),
        style = Stroke(width = 3.dp.toPx()),
    )
    drawRoundRect(
        color = frameColor,
        topLeft = rightLensRect.topLeft,
        size = rightLensRect.size,
        cornerRadius = CornerRadius(8.dp.toPx()),
        style = Stroke(width = 3.dp.toPx()),
    )
    drawLine(
        color = frameColor,
        start = Offset(leftLensRect.right, glassesY - lensH * 0.1f),
        end = Offset(rightLensRect.left, glassesY - lensH * 0.1f),
        strokeWidth = 3.5.dp.toPx(),
    )

    // Subtle glossy lens highlight
    drawLine(
        color = Color.White.copy(alpha = 0.30f),
        start = Offset(leftLensRect.left + 6.dp.toPx(), leftLensRect.top + 4.dp.toPx()),
        end = Offset(leftLensRect.left + 16.dp.toPx(), leftLensRect.bottom - 5.dp.toPx()),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = accentColor.copy(alpha = 0.25f),
        start = Offset(rightLensRect.left + 6.dp.toPx(), rightLensRect.top + 4.dp.toPx()),
        end = Offset(rightLensRect.left + 16.dp.toPx(), rightLensRect.bottom - 5.dp.toPx()),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawTalkingMouth(
    cx: Float,
    mouthCy: Float,
    r: Float,
    openness: Float,
    syllableMod: Float,
    banterLevel: BanterLevel,
) {
    if (openness < 0.04f) {
        // Confident expressive smirk / smile when listening or idle
        val smileDepth = when (banterLevel) {
            BanterLevel.CHILL -> r * 0.08f
            BanterLevel.STREET -> r * 0.11f
            BanterLevel.SAVAGE -> r * 0.14f
        }
        val smirkPath = Path().apply {
            moveTo(cx - r * 0.22f, mouthCy - r * 0.01f)
            quadraticTo(
                cx + r * 0.02f,
                mouthCy + smileDepth,
                cx + r * 0.25f,
                mouthCy - r * 0.04f,
            )
        }
        drawPath(
            path = smirkPath,
            color = Color(0xFF471C19),
            style = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round),
        )
        return
    }

    // Dynamic lip-sync mouth width & height modulated by live audio energy + syllable cadence
    val widthFactor = 1f + (syllableMod * 0.12f * openness)
    val halfW = r * (0.20f + openness * 0.08f) * widthFactor
    val upperLipCurve = r * (0.04f + openness * 0.02f)
    val lowerLipDrop = r * (0.08f + openness * 0.22f)

    val mouthPath = Path().apply {
        moveTo(cx - halfW, mouthCy)
        // Upper lip arch
        quadraticTo(cx, mouthCy - upperLipCurve, cx + halfW, mouthCy)
        // Lower lip curve opening downward
        cubicTo(
            cx + halfW * 0.72f,
            mouthCy + lowerLipDrop,
            cx - halfW * 0.72f,
            mouthCy + lowerLipDrop,
            cx - halfW,
            mouthCy,
        )
        close()
    }

    // Dark oral cavity
    drawPath(path = mouthPath, color = Color(0xFF2B0B10))

    // Clip teeth and tongue cleanly inside the dynamic mouth shape
    clipPath(mouthPath) {
        // Upper teeth row
        drawRoundRect(
            color = Color(0xFFF9F6F0),
            topLeft = Offset(cx - halfW * 0.80f, mouthCy - upperLipCurve),
            size = Size(halfW * 1.60f, r * (0.055f + openness * 0.025f)),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )

        // Expressive tongue inside lower mouth when open
        if (openness > 0.22f) {
            drawOval(
                color = Color(0xFFE05D68),
                topLeft = Offset(cx - halfW * 0.55f, mouthCy + lowerLipDrop * 0.42f),
                size = Size(halfW * 1.10f, lowerLipDrop * 0.75f),
            )
        }
    }

    // Lip outline
    drawPath(
        path = mouthPath,
        color = Color(0xFF6B2A26),
        style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawEqualizerArc(
    cx: Float,
    cy: Float,
    radius: Float,
    energy: Float,
    phaseOffset: Float,
    color: Color,
) {
    val barCount = 15
    val startDeg = 35f
    val endDeg = 145f
    for (i in 0 until barCount) {
        val t = i / (barCount - 1f)
        val deg = startDeg + t * (endDeg - startDeg)
        val rad = Math.toRadians(deg.toDouble())
        val wave = (0.4f + 0.6f * kotlin.math.abs(sin(phaseOffset + i * 0.7f)))
        val barLength = (4.dp.toPx()) + (energy * wave * 18.dp.toPx())

        val x1 = cx + (radius * cos(rad)).toFloat()
        val y1 = cy + (radius * sin(rad)).toFloat()
        val x2 = cx + ((radius + barLength) * cos(rad)).toFloat()
        val y2 = cy + ((radius + barLength) * sin(rad)).toFloat()

        drawLine(
            color = color.copy(alpha = 0.35f + energy * 0.55f),
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = 3.2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}
