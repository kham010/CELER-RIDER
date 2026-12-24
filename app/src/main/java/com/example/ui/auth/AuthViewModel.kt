package com.example.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.auth.RiderAuthServiceProvider
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderAuthRepository
import com.example.domain.auth.RiderAuthResult
import com.example.domain.auth.RiderProfile
import com.example.domain.auth.RiderSessionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthScreenError {
    INVALID_CREDENTIALS,
    REGISTER_FAILED_GENERIC,
    EMAIL_ALREADY_REGISTERED,
    INVALID_PHONE,
    WEAK_PASSWORD,
    NETWORK_ERROR,
    PROFILE_LOAD_FAILED,
    RESEND_FAILED,
    SESSION_REQUIRED_FOR_CONFIRM,
    UNKNOWN
}

sealed interface AuthGateDestination {
    data object Loading : AuthGateDestination
    data object Login : AuthGateDestination
    data object Register : AuthGateDestination
    data class EmailVerificationPending(
        val email: String,
        val cooldownSecondsRemaining: Int
    ) : AuthGateDestination
    data object NotRiderAccount : AuthGateDestination
    data class AccountStatus(val profile: RiderProfile) : AuthGateDestination
    data object ActiveApp : AuthGateDestination
}

data class AuthUiState(
    val destination: AuthGateDestination = AuthGateDestination.Loading,
    val isLoading: Boolean = false,
    val error: AuthScreenError? = null,
    val infoMessageKey: AuthInfoMessage? = null,
    val hasActiveSession: Boolean = false,
    val isDebugBypassActive: Boolean = false,
    val pendingEmail: String? = null,
    val resendCooldownSeconds: Int = 0
)

enum class AuthInfoMessage {
    CONFIRMATION_EMAIL_RESENT
}

/**
 * Coordinates Supabase rider authentication, account-status routing, and in-memory-only
 * pending credentials for email confirmation retries.
 */
class AuthViewModel(
    private val repository: RiderAuthRepository = RiderAuthServiceProvider.getRepository(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val isDebugBuild: Boolean = BuildConfig.DEBUG
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    // Kept strictly in memory — never written to DataStore, Room, or SavedStateHandle.
    private var pendingEmailInMemory: String? = null
    private var pendingPasswordInMemory: String? = null
    private var authenticatedEmailInMemory: String? = null
    private var cooldownEndMillis: Long = 0L
    private var cooldownJob: Job? = null
    private var activeProfileFetchJob: Job? = null
    private var showingRegister: Boolean = false
    private var showingPendingVerification: Boolean = false

    init {
        observeSession()
    }

    private fun observeSession() {
        viewModelScope.launch {
            repository.currentSession().collect { session ->
                when (session) {
                    is RiderSessionState.Loading -> {
                        if (!_uiState.value.isDebugBypassActive) {
                            _uiState.update {
                                it.copy(
                                    destination = AuthGateDestination.Loading,
                                    hasActiveSession = false
                                )
                            }
                        }
                    }
                    is RiderSessionState.Unauthenticated -> {
                        activeProfileFetchJob?.cancel()
                        authenticatedEmailInMemory = null
                        if (_uiState.value.isDebugBypassActive) {
                            _uiState.update {
                                it.copy(
                                    hasActiveSession = false,
                                    destination = AuthGateDestination.ActiveApp
                                )
                            }
                        } else {
                            val currentEmail = pendingEmailInMemory
                            val destination = when {
                                showingPendingVerification && !currentEmail.isNullOrBlank() ->
                                    AuthGateDestination.EmailVerificationPending(
                                        email = currentEmail,
                                        cooldownSecondsRemaining = currentCooldownSeconds()
                                    )
                                showingRegister -> AuthGateDestination.Register
                                else -> AuthGateDestination.Login
                            }
                            _uiState.update {
                                it.copy(
                                    destination = destination,
                                    hasActiveSession = false,
                                    isLoading = false
                                )
                            }
                        }
                    }
                    is RiderSessionState.Authenticated -> {
                        clearPendingCredentials()
                        authenticatedEmailInMemory = session.email
                        showingRegister = false
                        showingPendingVerification = false
                        _uiState.update {
                            it.copy(
                                hasActiveSession = true,
                                isDebugBypassActive = false,
                                error = null,
                                infoMessageKey = null
                            )
                        }
                        loadRiderProfile()
                    }
                }
            }
        }
    }

    fun switchToRegister() {
        showingRegister = true
        showingPendingVerification = false
        _uiState.update {
            it.copy(
                destination = AuthGateDestination.Register,
                error = null,
                infoMessageKey = null
            )
        }
    }

    fun switchToLogin() {
        showingRegister = false
        showingPendingVerification = false
        clearPendingCredentials()
        _uiState.update {
            it.copy(
                destination = AuthGateDestination.Login,
                error = null,
                infoMessageKey = null
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun signIn(email: String, password: String) {
        val validation = AuthFormValidator.validateLogin(email, password)
        if (!validation.isValid) {
            _uiState.update { it.copy(error = AuthScreenError.INVALID_CREDENTIALS) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, infoMessageKey = null) }
            when (val result = repository.signIn(validation.normalizedEmail, password)) {
                is RiderAuthResult.Success -> {
                    clearPendingCredentials()
                    _uiState.update { it.copy(isLoading = false, error = null) }
                }
                is RiderAuthResult.EmailNotConfirmed -> {
                    storePendingCredentialsInMemory(validation.normalizedEmail, password)
                    showingPendingVerification = true
                    showingRegister = false
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = null,
                            pendingEmail = validation.normalizedEmail,
                            destination = AuthGateDestination.EmailVerificationPending(
                                email = validation.normalizedEmail,
                                cooldownSecondsRemaining = currentCooldownSeconds()
                            )
                        )
                    }
                }
                is RiderAuthResult.InvalidCredentials,
                is RiderAuthResult.EmailAlreadyRegistered -> {
                    // Unified error message to avoid revealing whether an email is registered.
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.INVALID_CREDENTIALS)
                    }
                }
                is RiderAuthResult.NetworkError -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.NETWORK_ERROR)
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.UNKNOWN)
                    }
                }
            }
        }
    }

    fun signUp(email: String, password: String, confirmPassword: String, phone: String) {
        val validation = AuthFormValidator.validateRegister(email, phone, password, confirmPassword)
        if (!validation.isValid || validation.normalizedPhone == null) {
            val fieldError = when {
                !validation.isPhoneValid -> AuthScreenError.INVALID_PHONE
                !validation.isPasswordValid -> AuthScreenError.WEAK_PASSWORD
                else -> AuthScreenError.REGISTER_FAILED_GENERIC
            }
            _uiState.update { it.copy(error = fieldError) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, infoMessageKey = null) }
            when (repository.signUp(validation.normalizedEmail, password, validation.normalizedPhone)) {
                is RiderAuthResult.Success -> {
                    storePendingCredentialsInMemory(validation.normalizedEmail, password)
                    showingPendingVerification = true
                    showingRegister = false
                    startResendCooldown()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = null,
                            pendingEmail = validation.normalizedEmail,
                            resendCooldownSeconds = currentCooldownSeconds(),
                            destination = AuthGateDestination.EmailVerificationPending(
                                email = validation.normalizedEmail,
                                cooldownSecondsRemaining = currentCooldownSeconds()
                            )
                        )
                    }
                }
                is RiderAuthResult.InvalidPhone -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.INVALID_PHONE)
                    }
                }
                is RiderAuthResult.WeakPassword -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.WEAK_PASSWORD)
                    }
                }
                is RiderAuthResult.EmailAlreadyRegistered -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.EMAIL_ALREADY_REGISTERED)
                    }
                }
                is RiderAuthResult.NetworkError -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.NETWORK_ERROR)
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.REGISTER_FAILED_GENERIC)
                    }
                }
            }
        }
    }

    fun confirmEmailAndSignIn() {
        val email = pendingEmailInMemory
        val password = pendingPasswordInMemory
        if (email.isNullOrBlank() || password.isNullOrEmpty()) {
            showingPendingVerification = false
            showingRegister = false
            clearPendingCredentials()
            _uiState.update {
                it.copy(
                    destination = AuthGateDestination.Login,
                    error = AuthScreenError.SESSION_REQUIRED_FOR_CONFIRM,
                    infoMessageKey = null
                )
            }
            return
        }
        signIn(email, password)
    }

    fun resendConfirmationEmail() {
        val email = pendingEmailInMemory ?: return
        if (currentCooldownSeconds() > 0) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, infoMessageKey = null) }
            when (repository.resendConfirmationEmail(email)) {
                is RiderAuthResult.Success -> {
                    startResendCooldown()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            infoMessageKey = AuthInfoMessage.CONFIRMATION_EMAIL_RESENT,
                            resendCooldownSeconds = currentCooldownSeconds(),
                            destination = AuthGateDestination.EmailVerificationPending(
                                email = email,
                                cooldownSecondsRemaining = currentCooldownSeconds()
                            )
                        )
                    }
                }
                is RiderAuthResult.NetworkError -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.NETWORK_ERROR)
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.RESEND_FAILED)
                    }
                }
            }
        }
    }

    fun refreshAccountStatus() {
        loadRiderProfile()
    }

    fun showEmailVerificationPending() {
        val email = _uiState.value.pendingEmail ?: authenticatedEmailInMemory.orEmpty()
        showingPendingVerification = true
        showingRegister = false
        _uiState.update {
            it.copy(
                error = null,
                infoMessageKey = null,
                destination = AuthGateDestination.EmailVerificationPending(
                    email = email,
                    cooldownSecondsRemaining = currentCooldownSeconds()
                )
            )
        }
    }

    fun signOut() {
        clearPendingCredentials()
        showingRegister = false
        showingPendingVerification = false
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    infoMessageKey = null,
                    isDebugBypassActive = false
                )
            }
            val result = repository.signOut()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    hasActiveSession = false,
                    destination = AuthGateDestination.Login,
                    error = if (result is RiderAuthResult.NetworkError) AuthScreenError.NETWORK_ERROR else null
                )
            }
        }
    }

    fun bypassGateForDebug() {
        if (!isDebugBuild) return
        clearPendingCredentials()
        showingRegister = false
        showingPendingVerification = false
        _uiState.update {
            it.copy(
                isDebugBypassActive = true,
                destination = AuthGateDestination.ActiveApp,
                error = null,
                infoMessageKey = null
            )
        }
    }

    private fun loadRiderProfile() {
        activeProfileFetchJob?.cancel()
        activeProfileFetchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            when (val result = repository.fetchRiderProfile()) {
                is RiderAuthResult.Success -> {
                    val profile = result.data
                    val destination = when {
                        profile == null -> AuthGateDestination.NotRiderAccount
                        profile.accountStatus == RiderAccountStatus.ACTIVE -> AuthGateDestination.ActiveApp
                        else -> AuthGateDestination.AccountStatus(profile)
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            destination = destination,
                            error = null
                        )
                    }
                }
                is RiderAuthResult.NetworkError -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.NETWORK_ERROR)
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(isLoading = false, error = AuthScreenError.PROFILE_LOAD_FAILED)
                    }
                }
            }
        }
    }

    private fun storePendingCredentialsInMemory(email: String, password: String) {
        pendingEmailInMemory = email
        pendingPasswordInMemory = password
    }

    private fun clearPendingCredentials() {
        pendingEmailInMemory = null
        pendingPasswordInMemory = null
        cooldownJob?.cancel()
        cooldownJob = null
        cooldownEndMillis = 0L
        _uiState.update { it.copy(pendingEmail = null, resendCooldownSeconds = 0) }
    }

    private fun currentCooldownSeconds(): Int {
        val remainingMs = cooldownEndMillis - clock()
        if (remainingMs <= 0L) return 0
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    private fun startResendCooldown() {
        cooldownEndMillis = clock() + RESEND_COOLDOWN_MS
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            while (true) {
                val seconds = currentCooldownSeconds()
                val email = pendingEmailInMemory
                _uiState.update { current ->
                    val nextDestination = if (
                        current.destination is AuthGateDestination.EmailVerificationPending &&
                        !email.isNullOrBlank()
                    ) {
                        AuthGateDestination.EmailVerificationPending(email, seconds)
                    } else {
                        current.destination
                    }
                    current.copy(
                        resendCooldownSeconds = seconds,
                        destination = nextDestination
                    )
                }
                if (seconds <= 0) break
                delay(1_000L)
            }
        }
    }

    override fun onCleared() {
        cooldownJob?.cancel()
        activeProfileFetchJob?.cancel()
        pendingPasswordInMemory = null
        super.onCleared()
    }

    companion object {
        const val RESEND_COOLDOWN_SECONDS: Int = 60
        private const val RESEND_COOLDOWN_MS: Long = RESEND_COOLDOWN_SECONDS * 1_000L

        fun factory(
            repository: RiderAuthRepository = RiderAuthServiceProvider.getRepository()
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AuthViewModel(repository = repository) as T
            }
        }
    }
}
