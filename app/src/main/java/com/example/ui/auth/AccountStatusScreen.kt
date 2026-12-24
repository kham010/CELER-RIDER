package com.example.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderProfile
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold

@Composable
fun AccountStatusScreen(
    profile: RiderProfile?,
    isNotRiderAccount: Boolean,
    isLoading: Boolean,
    error: AuthScreenError?,
    onRefreshStatus: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current

    val (title, body, icon, tint, screenTag) = when {
        isNotRiderAccount || profile == null -> StatusDisplay(
            title = strings.auth.notRiderTitle,
            body = strings.auth.notRiderBody,
            icon = Icons.Filled.PersonOff,
            tint = StatusError,
            tag = "auth_status_not_rider_screen"
        )
        profile.accountStatus == RiderAccountStatus.PENDING_REVIEW -> StatusDisplay(
            title = strings.auth.pendingReviewTitle,
            body = strings.auth.pendingReviewBody,
            icon = Icons.Filled.HourglassTop,
            tint = StatusWarning,
            tag = "auth_status_pending_review_screen"
        )
        profile.accountStatus == RiderAccountStatus.REJECTED -> StatusDisplay(
            title = strings.auth.rejectedTitle,
            body = strings.auth.rejectedBody,
            icon = Icons.Filled.Cancel,
            tint = StatusError,
            tag = "auth_status_rejected_screen"
        )
        profile.accountStatus == RiderAccountStatus.SUSPENDED -> StatusDisplay(
            title = strings.auth.suspendedTitle,
            body = strings.auth.suspendedBody,
            icon = Icons.Filled.Block,
            tint = StatusError,
            tag = "auth_status_suspended_screen"
        )
        else -> StatusDisplay(
            title = strings.auth.profileIncompleteTitle,
            body = strings.auth.profileIncompleteBody,
            icon = Icons.Filled.Badge,
            tint = ZelligeArchGold,
            tag = "auth_status_profile_incomplete_screen"
        )
    }

    AuthScreenScaffold(
        title = title,
        modifier = modifier.testTag(screenTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = tint,
            modifier = Modifier
                .size(56.dp)
                .align(Alignment.CenterHorizontally)
        )

        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        if (!isNotRiderAccount &&
            profile?.accountStatus == RiderAccountStatus.REJECTED &&
            !profile.rejectionReason.isNullOrBlank()
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StatusError.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auth_rejection_reason_card")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = strings.auth.rejectionReasonLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = StatusError
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = profile.rejectionReason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        if (error != null) {
            AuthBannerMessage(
                message = strings.auth.errorMessage(error),
                isError = true,
                modifier = Modifier.testTag("auth_status_error_banner")
            )
        }

        if (!isNotRiderAccount && profile?.accountStatus == RiderAccountStatus.PENDING_REVIEW) {
            ZelligeGradientButton(
                onClick = onRefreshStatus,
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auth_status_refresh_btn")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.auth.refreshStatusAction,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_status_sign_out_btn")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Logout,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = strings.auth.signOutAction)
        }
    }
}

private data class StatusDisplay(
    val title: String,
    val body: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val tint: Color,
    val tag: String
)
