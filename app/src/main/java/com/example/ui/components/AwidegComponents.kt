package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.network.NetworkFetchResult
import com.example.data.network.RemoteImageLoader
import com.example.ui.theme.LocalAwidegStrings
import com.example.ui.theme.LocalSharedUiStrings
import com.example.ui.theme.MoroccanNavy
import com.example.ui.theme.MoroccanNavySurface
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeCream
import com.example.ui.theme.ZelligeGold
import com.example.ui.theme.ZelligeTerracottaStart
import java.util.Locale

fun formatCentimesMad(centimes: Long): String {
    val sign = if (centimes < 0L) "-" else ""
    val absCentimes = if (centimes == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(centimes)
    val whole = absCentimes / 100L
    val fraction = absCentimes % 100L
    return String.format(Locale.US, "%s%d.%02d MAD", sign, whole, fraction)
}

@Composable
fun AwidegTopBar(
    modifier: Modifier = Modifier
) {
    val strings = LocalAwidegStrings.current
    Surface(
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AwidegArchEmblem(sizeDp = 38.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = if (strings.brandName == "Awideg") "awideg" else strings.brandName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = strings.brandTagline,
                        style = MaterialTheme.typography.labelSmall,
                        color = ZelligeArchGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.14f))
        }
    }
}

@Composable
fun OfflineStatusBanner(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mStrings = LocalSharedUiStrings.current
    Surface(
        color = MoroccanNavySurface,
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("offline_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.WifiOff,
                contentDescription = mStrings.offlineBannerTitle,
                tint = StatusWarning,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = mStrings.offlineBannerTitle,
                style = MaterialTheme.typography.labelMedium,
                color = ZelligeCream,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("offline_retry_btn")
            ) {
                Text(
                    text = mStrings.retryLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = ZelligeArchGold,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun SafeRemoteImage(
    imageUrl: String?,
    @DrawableRes fallbackRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    isOnline: Boolean = LocalNetworkOnline.current,
    loader: RemoteImageLoader? = null
) {
    val activeLoader = remember(loader) { loader ?: RemoteImageLoader() }
    var remoteBitmap by remember(imageUrl) {
        mutableStateOf(imageUrl?.let { activeLoader.getCached(it) })
    }

    LaunchedEffect(imageUrl, isOnline) {
        if (!imageUrl.isNullOrBlank() && remoteBitmap == null && isOnline) {
            when (val res = activeLoader.load(imageUrl, isOnline = true)) {
                is NetworkFetchResult.Success -> remoteBitmap = res.data
                is NetworkFetchResult.Failure -> Unit
            }
        }
    }

    val loaded = remoteBitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Image(
            painter = painterResource(id = fallbackRes),
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    }
}

@Composable
fun DeliveryProgressStepper(
    stepLabels: List<String>,
    currentStepIndex: Int,
    isCompleted: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            stepLabels.forEachIndexed { index, _ ->
                val done = currentStepIndex >= index
                val active = currentStepIndex == index
                Box(
                    modifier = Modifier
                        .size(if (active) 22.dp else 16.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> ZelligeTerracottaStart
                                done -> ZelligeGold
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (done) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = if (active) Color.White else MoroccanNavy,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                if (index < stepLabels.lastIndex) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .background(
                                if (currentStepIndex > index) ZelligeGold
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        val currentLabel = stepLabels.getOrElse(currentStepIndex) { "" }
        Text(
            text = currentLabel,
            style = MaterialTheme.typography.labelLarge,
            color = if (isCompleted) StatusSuccess else ZelligeArchGold
        )
    }
}

