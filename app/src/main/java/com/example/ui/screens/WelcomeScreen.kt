package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.i18n.AppLanguage
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.components.ZelligeOrnamentOverlay
import com.example.ui.theme.LocalAppLanguage
import com.example.ui.theme.LocalAwidegStrings
import com.example.ui.theme.MoroccanNavy
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import kotlinx.coroutines.delay

@Composable
fun WelcomeScreen(
    onGetStarted: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAwidegStrings.current
    val currentLanguage = LocalAppLanguage.current

    var entered by remember { mutableStateOf(false) }
    var showLogo by remember { mutableStateOf(false) }
    var showBottomContent by remember { mutableStateOf(false) }

    // -1f = off-screen left, 0f = center hero stage, +1f = off-screen right
    val riderProgress = remember { Animatable(-1f) }
    // 0f -> 1f cinematic golden burst ring progress when logo appears
    val ringBurst = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        entered = true
        delay(100L)
        // 1. Rider drives in from off-screen left to center hero stage
        riderProgress.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing)
        )
        // Brief beat before accelerating away
        delay(200L)
        // 2. Rider accelerates off-screen right until completely gone
        riderProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 620,
                easing = CubicBezierEasing(0.45f, 0f, 0.88f, 0.35f)
            )
        )
        // 3. Reveal logo in the rider's place with cinematic light burst & zoom
        showLogo = true
        ringBurst.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(showLogo) {
        if (showLogo) {
            delay(240L)
            showBottomContent = true
        }
    }

    // Background ornaments entrance
    val ornamentFade by animateFloatAsState(
        targetValue = if (entered) 1f else 0.25f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ornamentFade"
    )

    // Cinematic logo reveal animations (only after rider exits screen)
    val logoAlpha by animateFloatAsState(
        targetValue = if (showLogo) 1f else 0f,
        animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
        label = "logoAlpha"
    )
    val logoScale by animateFloatAsState(
        targetValue = if (showLogo) 1f else 0.62f,
        animationSpec = spring(
            dampingRatio = 0.70f,
            stiffness = Spring.StiffnessLow
        ),
        label = "logoScale"
    )
    val logoOffsetY by animateDpAsState(
        targetValue = if (showLogo) 0.dp else 18.dp,
        animationSpec = spring(
            dampingRatio = 0.74f,
            stiffness = Spring.StiffnessLow
        ),
        label = "logoOffsetY"
    )

    // Welcome copy & CTA button reveal (after logo begins blooming in)
    val copyAlpha by animateFloatAsState(
        targetValue = if (showBottomContent) 1f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "copyAlpha"
    )
    val copyOffsetY by animateDpAsState(
        targetValue = if (showBottomContent) 0.dp else 24.dp,
        animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
        label = "copyOffsetY"
    )
    val ctaAlpha by animateFloatAsState(
        targetValue = if (showBottomContent) 1f else 0f,
        animationSpec = tween(durationMillis = 480, delayMillis = 120, easing = FastOutSlowInEasing),
        label = "ctaAlpha"
    )
    val ctaOffsetY by animateDpAsState(
        targetValue = if (showBottomContent) 0.dp else 34.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "ctaOffsetY"
    )
    val ctaScale by animateFloatAsState(
        targetValue = if (showBottomContent) 1f else 0.88f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "ctaScale"
    )

    // Continuous living ambient animations
    val infiniteTransition = rememberInfiniteTransition(label = "welcomeAmbient")
    val engineBounceDp by infiniteTransition.animateFloat(
        initialValue = 1.5f,
        targetValue = -4.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "engineBounceY"
    )
    val logoGlowBreathe by infiniteTransition.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logoGlowBreathe"
    )
    val ornamentBreathe by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ornamentBreathe"
    )
    val arrowShiftDp by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 4.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "arrowShift"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MoroccanNavy)
            .clipToBounds()
    ) {
        val travelHalfDp = maxWidth / 2f + 175.dp
        val currentProgress = riderProgress.value
        val riderX = travelHalfDp * currentProgress
        // Subtle wheelie tilt upward as the scooter launches & accelerates right
        val riderLaunchTilt = if (currentProgress > 0f) -3.5f * currentProgress else -1.0f

        // Refined Moroccan Zellige & Horseshoe Arch ornamentation with gentle breathing shimmer
        ZelligeOrnamentOverlay(
            baseColor = MoroccanNavy,
            intensity = ornamentFade * ornamentBreathe
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .widthIn(max = 520.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = ornamentFade },
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            val selected = lang == currentLanguage
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) ZelligeTerracottaStart else Color.Transparent)
                                    .clickable { onSelectLanguage(lang) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("welcome_lang_${lang.code}")
                            ) {
                                Text(
                                    text = lang.code.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // Shared Center Hero Stage:
            // 1) Rider launches from left to right until disappearing completely
            // 2) Logo then blooms into the exact same center hero spot with a cinematic aura
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (currentProgress < 0.99f) {
                    Box(
                        modifier = Modifier
                            .absoluteOffset(x = riderX, y = engineBounceDp.dp)
                            .size(width = 290.dp, height = 220.dp)
                            .graphicsLayer {
                                rotationZ = riderLaunchTilt
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_welcome_rider),
                            contentDescription = strings.brandName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (showLogo) {
                    val burstProgress = ringBurst.value
                    val ringAlpha = (1f - burstProgress) * 0.55f

                    // Soft golden aura + expanding cinematic ring behind the transparent logo
                    Canvas(
                        modifier = Modifier
                            .size(300.dp)
                            .graphicsLayer { alpha = logoAlpha }
                    ) {
                        val maxR = size.minDimension * 0.5f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.0f to ZelligeArchGold.copy(alpha = logoGlowBreathe),
                                    0.45f to ZelligeTerracottaStart.copy(alpha = logoGlowBreathe * 0.45f),
                                    1.0f to Color.Transparent
                                ),
                                center = center,
                                radius = maxR
                            ),
                            radius = maxR
                        )
                        if (ringAlpha > 0.01f) {
                            drawCircle(
                                color = ZelligeArchGold.copy(alpha = ringAlpha),
                                radius = maxR * (0.28f + burstProgress * 0.68f),
                                style = Stroke(width = (3.dp.toPx() * (1f - burstProgress * 0.7f)).coerceAtLeast(1f))
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(235.dp)
                            .offset(y = logoOffsetY)
                            .graphicsLayer {
                                alpha = logoAlpha
                                scaleX = logoScale
                                scaleY = logoScale
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_awideg_logo),
                            contentDescription = strings.brandName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Welcome copy + clean gradient CTA button (appears at bottom after rider exits)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset(y = copyOffsetY)
                        .graphicsLayer { alpha = copyAlpha }
                ) {
                    Text(
                        text = strings.welcomeTitle,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = strings.welcomeSubtitle,
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = Color(0xFFCBD5E1).copy(alpha = 0.92f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 290.dp)
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                ZelligeGradientButton(
                    onClick = onGetStarted,
                    enabled = showBottomContent,
                    height = 54.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = ctaOffsetY)
                        .graphicsLayer {
                            alpha = ctaAlpha
                            scaleX = ctaScale
                            scaleY = ctaScale
                        }
                        .testTag("welcome_get_started_btn")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Spacer(modifier = Modifier.width(20.dp))
                        Text(
                            text = strings.welcomeCta,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = strings.welcomeCta,
                            tint = Color.White,
                            modifier = Modifier
                                .size(22.dp)
                                .offset(x = arrowShiftDp.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
