package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.MoroccanNavy
import com.example.ui.theme.ZelligeAmberBorder
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeClay
import com.example.ui.theme.ZelligeCobalt
import com.example.ui.theme.ZelligeCream
import com.example.ui.theme.ZelligeGold
import com.example.ui.theme.ZelligeTerracottaEnd
import com.example.ui.theme.ZelligeTerracottaStart

@Composable
fun AwidegArchEmblem(
    modifier: Modifier = Modifier,
    sizeDp: Dp = 40.dp
) {
    Image(
        painter = painterResource(id = R.drawable.ic_awideg_emblem),
        contentDescription = "awideg",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(sizeDp)
    )
}

/**
 * Shared Moroccan Zellige ornamentation extracted from the reference design:
 * - Top-right dense zellige rosette lattice + stepped Moroccan horseshoe arch
 * - Upper-mid-left muted zellige edge strip
 * - Bottom-left warm zellige corner mosaic
 * - Subtle micro-diamond flecks (no prominent side stars)
 */
@Composable
fun ZelligeOrnamentOverlay(
    baseColor: Color,
    intensity: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        // 1. Top-right dense Zellige mosaic + stepped Moroccan Horseshoe Arch
        Canvas(
            modifier = Modifier
                .align(androidx.compose.ui.AbsoluteAlignment.TopRight)
                .size(width = 215.dp, height = 290.dp)
        ) {
            val w = size.width
            val h = size.height

            clipRect {
                drawZelligeMosaic(
                    alphaMultiplier = 0.56f * intensity,
                    strokeBase = baseColor,
                    tileDp = 50.dp
                )
            }
            // Smooth radial fade keeping the top-right corner vivid and unmistakable
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.42f to Color.Transparent,
                        0.76f to baseColor.copy(alpha = 0.70f),
                        1.0f to baseColor
                    ),
                    center = Offset(w * 0.92f, h * 0.08f),
                    radius = size.maxDimension * 0.92f
                )
            )

            // Signature stepped Moroccan Horseshoe Arch silhouette
            val archBrush = Brush.verticalGradient(
                colors = listOf(
                    ZelligeArchGold.copy(alpha = 0.34f * intensity),
                    ZelligeArchGold.copy(alpha = 0.22f * intensity),
                    Color.Transparent
                )
            )
            val innerArchBrush = Brush.verticalGradient(
                colors = listOf(
                    ZelligeArchGold.copy(alpha = 0.20f * intensity),
                    ZelligeTerracottaStart.copy(alpha = 0.12f * intensity),
                    Color.Transparent
                )
            )

            fun buildHorseshoeArch(
                cx: Float,
                topY: Float,
                neckY: Float,
                shoulderY: Float,
                bottomY: Float,
                halfWidth: Float,
                neckWidth: Float
            ): Path = Path().apply {
                // Left leg up to stepped shoulder
                moveTo(cx - halfWidth, bottomY)
                lineTo(cx - halfWidth, shoulderY)
                lineTo(cx - neckWidth, shoulderY)
                lineTo(cx - neckWidth, neckY)
                // Horseshoe dome left -> Moorish apex
                cubicTo(
                    cx - halfWidth * 1.15f, neckY - halfWidth * 0.55f,
                    cx - halfWidth * 0.65f, topY + halfWidth * 0.25f,
                    cx, topY
                )
                // Moorish apex -> right horseshoe dome
                cubicTo(
                    cx + halfWidth * 0.65f, topY + halfWidth * 0.25f,
                    cx + halfWidth * 1.15f, neckY - halfWidth * 0.55f,
                    cx + neckWidth, neckY
                )
                lineTo(cx + neckWidth, shoulderY)
                lineTo(cx + halfWidth, shoulderY)
                lineTo(cx + halfWidth, bottomY)
            }

            val outerArch = buildHorseshoeArch(
                cx = w * 0.54f,
                topY = h * 0.09f,
                neckY = h * 0.36f,
                shoulderY = h * 0.42f,
                bottomY = h * 0.86f,
                halfWidth = w * 0.27f,
                neckWidth = w * 0.22f
            )
            drawPath(outerArch, brush = archBrush, style = Stroke(width = 1.6.dp.toPx()))

            val innerArch = buildHorseshoeArch(
                cx = w * 0.54f,
                topY = h * 0.13f,
                neckY = h * 0.36f,
                shoulderY = h * 0.42f,
                bottomY = h * 0.82f,
                halfWidth = w * 0.22f,
                neckWidth = w * 0.18f
            )
            drawPath(innerArch, brush = innerArchBrush, style = Stroke(width = 1.dp.toPx()))
        }

        // 2. Upper-middle-left muted Zellige lattice strip
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(y = (-75).dp)
                .width(68.dp)
                .height(210.dp)
        ) {
            clipRect {
                drawZelligeMosaic(
                    alphaMultiplier = 0.24f * intensity,
                    strokeBase = baseColor,
                    tileDp = 38.dp
                )
            }
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, baseColor.copy(alpha = 0.65f), baseColor)
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to baseColor,
                        0.28f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to baseColor
                    )
                )
            )
        }

        // 3. Bottom-left warm Zellige edge & corner mosaic
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(width = 195.dp, height = 250.dp)
        ) {
            clipRect {
                drawZelligeMosaic(
                    alphaMultiplier = 0.38f * intensity,
                    strokeBase = baseColor,
                    tileDp = 42.dp
                )
            }
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Transparent, baseColor.copy(alpha = 0.70f), baseColor),
                    center = Offset(size.width * 0.10f, size.height * 0.90f),
                    radius = size.maxDimension * 0.78f
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to baseColor,
                        0.32f to Color.Transparent,
                        1.0f to Color.Transparent
                    )
                )
            )
        }

        // 4. Tiny subtle micro-diamond flecks (no large stars)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            fun drawMicroDiamond(center: Offset, r: Float, color: Color) {
                val p = Path().apply {
                    moveTo(center.x, center.y - r)
                    lineTo(center.x + r, center.y)
                    lineTo(center.x, center.y + r)
                    lineTo(center.x - r, center.y)
                    close()
                }
                drawPath(p, color.copy(alpha = 0.55f * intensity))
            }
            drawMicroDiamond(Offset(w * 0.11f, h * 0.43f), 4.dp.toPx(), ZelligeArchGold)
            drawMicroDiamond(Offset(w * 0.14f, h * 0.48f), 2.5.dp.toPx(), ZelligeCobalt)
            drawMicroDiamond(Offset(w * 0.89f, h * 0.38f), 3.5.dp.toPx(), ZelligeArchGold)
            drawMicroDiamond(Offset(w * 0.87f, h * 0.60f), 3.dp.toPx(), ZelligeClay)
        }
    }
}

@Composable
fun ZelligeInnerBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        ZelligeOrnamentOverlay(
            baseColor = bg,
            intensity = 0.72f
        )
        content()
    }
}

@Composable
fun ZelligeGradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) ZelligeAmberBorder.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        color = Color.Transparent,
        modifier = modifier
            .height(height)
            .then(
                if (enabled) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(50),
                        ambientColor = ZelligeTerracottaStart,
                        spotColor = ZelligeTerracottaStart
                    )
                } else Modifier
            )
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(ZelligeTerracottaStart, ZelligeTerracottaEnd)))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content
            )
        }
    }
}

fun DrawScope.drawZelligeMosaic(
    alphaMultiplier: Float,
    strokeBase: Color = MoroccanNavy,
    tileDp: Dp = 44.dp
) {
    val tilePx = tileDp.toPx()
    val cols = (size.width / tilePx).toInt() + 2
    val rows = (size.height / tilePx).toInt() + 2
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            translate(left = c * tilePx, top = r * tilePx) {
                drawSingleZelligeTile(tilePx, alphaMultiplier, strokeBase)
            }
        }
    }
}

private fun DrawScope.drawSingleZelligeTile(
    tileSize: Float,
    alpha: Float,
    strokeBase: Color
) {
    val s = tileSize / 60f
    fun pt(x: Float, y: Float) = Offset(x * s, y * s)

    fun poly(color: Color, vararg coords: Pair<Float, Float>) {
        val path = Path().apply {
            moveTo(coords[0].first * s, coords[0].second * s)
            for (i in 1 until coords.size) {
                lineTo(coords[i].first * s, coords[i].second * s)
            }
            close()
        }
        drawPath(path, color.copy(alpha = alpha))
        drawPath(path, strokeBase.copy(alpha = alpha), style = Stroke(width = 1.2f * s))
    }

    poly(ZelligeCobalt, 30f to 3f, 35f to 12f, 30f to 18f, 25f to 12f)
    poly(ZelligeCobalt, 30f to 57f, 35f to 48f, 30f to 42f, 25f to 48f)
    poly(ZelligeCobalt, 3f to 30f, 12f to 25f, 18f to 30f, 12f to 35f)
    poly(ZelligeCobalt, 57f to 30f, 48f to 25f, 42f to 30f, 48f to 35f)

    poly(ZelligeClay, 11f to 11f, 20f to 14f, 21f to 21f, 14f to 20f)
    poly(ZelligeClay, 49f to 11f, 40f to 14f, 39f to 21f, 46f to 20f)
    poly(ZelligeClay, 11f to 49f, 20f to 46f, 21f to 39f, 14f to 40f)
    poly(ZelligeClay, 49f to 49f, 40f to 46f, 39f to 39f, 46f to 40f)

    poly(ZelligeCream, 18f to 6f, 24f to 12f, 18f to 16f, 14f to 10f)
    poly(ZelligeCream, 42f to 6f, 36f to 12f, 42f to 16f, 46f to 10f)
    poly(ZelligeCream, 18f to 54f, 24f to 48f, 18f to 44f, 14f to 50f)
    poly(ZelligeCream, 42f to 54f, 36f to 48f, 42f to 44f, 46f to 50f)
    poly(ZelligeCream, 6f to 18f, 12f to 24f, 16f to 18f, 10f to 14f)
    poly(ZelligeCream, 54f to 18f, 48f to 24f, 44f to 18f, 50f to 14f)
    poly(ZelligeCream, 6f to 42f, 12f to 36f, 16f to 42f, 10f to 46f)
    poly(ZelligeCream, 54f to 42f, 48f to 36f, 44f to 42f, 50f to 46f)

    drawRect(
        color = ZelligeGold.copy(alpha = alpha),
        topLeft = pt(20f, 20f),
        size = Size(20f * s, 20f * s)
    )
    rotate(45f, pivot = pt(30f, 30f)) {
        drawRect(
            color = ZelligeClay.copy(alpha = alpha),
            topLeft = pt(20f, 20f),
            size = Size(20f * s, 20f * s)
        )
    }
    poly(
        ZelligeCream,
        30f to 22f, 33f to 27f, 38f to 30f, 33f to 33f,
        30f to 38f, 27f to 33f, 22f to 30f, 27f to 27f
    )
    drawCircle(
        color = ZelligeCobalt.copy(alpha = alpha),
        radius = 3f * s,
        center = pt(30f, 30f)
    )

    poly(ZelligeGold, 0f to 0f, 8f to 0f, 4f to 8f, 0f to 8f)
    poly(ZelligeGold, 60f to 0f, 52f to 0f, 56f to 8f, 60f to 8f)
    poly(ZelligeGold, 0f to 60f, 8f to 60f, 4f to 52f, 0f to 52f)
    poly(ZelligeGold, 60f to 60f, 52f to 60f, 56f to 52f, 60f to 52f)
}
