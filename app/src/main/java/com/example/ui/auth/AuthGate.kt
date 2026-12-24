package com.example.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.BuildConfig
import com.example.data.auth.RiderAuthServiceProvider
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderAuthRepository
import com.example.i18n.AppLanguage
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.onboarding.ProfileSetupScreen
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.ZelligeArchGold

/**
 * Wraps the existing Rider app content and routes users strictly according to Supabase
 * session state and public.riders.account_status.
 */
@Composable
fun AuthGate(
    repository: RiderAuthRepository = RiderAuthServiceProvider.getRepository(),
    onSelectLanguage: ((AppLanguage) -> Unit)? = null,
    authViewModel: AuthViewModel = viewModel(
        factory = remember(repository) { AuthViewModel.factory(repository) }
    ),
    content: @Composable (hasActiveSession: Boolean, onSignOut: () -> Unit) -> Unit
) {
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalRiderStrings.current

    when (val destination = authState.destination) {
        is AuthGateDestination.Loading -> {
            AuthScreenScaffold(
                title = strings.auth.loadingLabel,
                modifier = Modifier.testTag("auth_loading_screen")
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val loadingError = authState.error
                    if (loadingError != null) {
                        AuthBannerMessage(
                            message = strings.auth.errorMessage(loadingError),
                            isError = true,
                            modifier = Modifier.testTag("auth_loading_error_banner")
                        )
                        ZelligeGradientButton(
                            onClick = authViewModel::refreshAccountStatus,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_loading_retry_btn")
                        ) {
                            Text(
                                text = strings.auth.retryAction,
                                style = MaterialTheme.typography.labelLarge,
                                color = androidx.compose.ui.graphics.Color.White
                            )
                        }
                        if (authState.hasActiveSession) {
                            OutlinedButton(
                                onClick = authViewModel::signOut,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_loading_sign_out_btn")
                            ) {
                                Text(text = strings.auth.signOutAction)
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        CircularProgressIndicator(color = ZelligeArchGold)
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
        is AuthGateDestination.Login -> {
            LoginScreen(
                isLoading = authState.isLoading,
                error = authState.error,
                onSignIn = authViewModel::signIn,
                onCreateAccountClick = authViewModel::switchToRegister,
                onSelectLanguage = onSelectLanguage,
                onDebugBypassClick = if (BuildConfig.DEBUG) authViewModel::bypassGateForDebug else null
            )
        }
        is AuthGateDestination.Register -> {
            RegisterScreen(
                isLoading = authState.isLoading,
                error = authState.error,
                onSignUp = authViewModel::signUp,
                onBackToLoginClick = authViewModel::switchToLogin,
                onSelectLanguage = onSelectLanguage
            )
        }
        is AuthGateDestination.EmailVerificationPending -> {
            EmailVerificationPendingScreen(
                email = destination.email,
                cooldownSecondsRemaining = destination.cooldownSecondsRemaining,
                isLoading = authState.isLoading,
                error = authState.error,
                infoMessage = authState.infoMessageKey,
                onConfirmedClick = authViewModel::confirmEmailAndSignIn,
                onResendClick = authViewModel::resendConfirmationEmail,
                onBackToLoginClick = authViewModel::switchToLogin
            )
        }
        is AuthGateDestination.NotRiderAccount -> {
            AccountStatusScreen(
                profile = null,
                isNotRiderAccount = true,
                isLoading = authState.isLoading,
                error = authState.error,
                onRefreshStatus = authViewModel::refreshAccountStatus,
                onSignOut = authViewModel::signOut
            )
        }
        is AuthGateDestination.AccountStatus -> {
            val status = destination.profile.accountStatus
            if (status == RiderAccountStatus.PROFILE_INCOMPLETE || status == RiderAccountStatus.REJECTED) {
                ProfileSetupScreen(
                    profile = destination.profile,
                    onSignOut = authViewModel::signOut,
                    onSubmittedToReview = authViewModel::refreshAccountStatus,
                    onEmailNotConfirmed = authViewModel::showEmailVerificationPending
                )
            } else {
                AccountStatusScreen(
                    profile = destination.profile,
                    isNotRiderAccount = false,
                    isLoading = authState.isLoading,
                    error = authState.error,
                    onRefreshStatus = authViewModel::refreshAccountStatus,
                    onSignOut = authViewModel::signOut
                )
            }
        }
        is AuthGateDestination.ActiveApp -> {
            content(authState.hasActiveSession, authViewModel::signOut)
        }
    }
}
