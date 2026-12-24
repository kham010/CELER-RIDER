package com.example.auth

import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderAuthResult
import com.example.domain.auth.RiderProfile
import com.example.domain.auth.RiderSessionState
import com.example.ui.auth.AuthGateDestination
import com.example.ui.auth.AuthInfoMessage
import com.example.ui.auth.AuthScreenError
import com.example.ui.auth.AuthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private var fakeNowMillis = 1_000_000L

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeNowMillis = 1_000_000L
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `signIn success with ACTIVE profile transitions to ActiveApp`() = runTest(testDispatcher) {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Unauthenticated,
            signInResult = RiderAuthResult.Success(Unit),
            profileResult = RiderAuthResult.Success(
                RiderProfile(
                    id = "rider-1",
                    fullName = "Amine",
                    phone = "+212612345678",
                    city = "Rabat",
                    vehicleType = "scooter",
                    accountStatus = RiderAccountStatus.ACTIVE,
                    rejectionReason = null
                )
            )
        )
        val vm = AuthViewModel(repository = repo, clock = { fakeNowMillis }, isDebugBuild = false)
        runCurrent()
        assertEquals(AuthGateDestination.Login, vm.uiState.value.destination)

        vm.signIn("amine@awideg.ma", "secret123")
        runCurrent()

        assertEquals(AuthGateDestination.ActiveApp, vm.uiState.value.destination)
        assertTrue(vm.uiState.value.hasActiveSession)
        assertNull(vm.uiState.value.error)
        assertEquals(1, repo.fetchProfileCalls)
    }

    @Test
    fun `signIn invalid credentials keeps user on Login with unified error`() = runTest(testDispatcher) {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Unauthenticated,
            signInResult = RiderAuthResult.InvalidCredentials
        )
        val vm = AuthViewModel(repository = repo, clock = { fakeNowMillis }, isDebugBuild = false)
        runCurrent()

        vm.signIn("unknown@awideg.ma", "wrongpass")
        runCurrent()

        assertEquals(AuthGateDestination.Login, vm.uiState.value.destination)
        assertEquals(AuthScreenError.INVALID_CREDENTIALS, vm.uiState.value.error)
        assertFalse(vm.uiState.value.hasActiveSession)
    }

    @Test
    fun `signIn email not confirmed navigates to EmailVerificationPending and allows in-memory retry`() = runTest(testDispatcher) {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Unauthenticated,
            signInResult = RiderAuthResult.EmailNotConfirmed,
            profileResult = RiderAuthResult.Success(
                RiderProfile(
                    id = "rider-1",
                    fullName = "Nadia",
                    phone = "+212612345678",
                    city = "Casablanca",
                    vehicleType = "bike",
                    accountStatus = RiderAccountStatus.PENDING_REVIEW,
                    rejectionReason = null
                )
            )
        )
        val vm = AuthViewModel(repository = repo, clock = { fakeNowMillis }, isDebugBuild = false)
        runCurrent()

        vm.signIn("nadia@awideg.ma", "strongpass1")
        runCurrent()

        val pending = vm.uiState.value.destination as AuthGateDestination.EmailVerificationPending
        assertEquals("nadia@awideg.ma", pending.email)
        assertEquals(0, pending.cooldownSecondsRemaining)

        // Simulate user clicking link in email, then pressing "I confirmed my email"
        repo.signInResult = RiderAuthResult.Success(Unit)
        vm.confirmEmailAndSignIn()
        runCurrent()

        assertEquals(2, repo.signInCalls)
        val statusDest = vm.uiState.value.destination as AuthGateDestination.AccountStatus
        assertEquals(RiderAccountStatus.PENDING_REVIEW, statusDest.profile.accountStatus)
    }

    @Test
    fun `signIn network error reports NetworkError and stays on Login`() = runTest(testDispatcher) {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Unauthenticated,
            signInResult = RiderAuthResult.NetworkError
        )
        val vm = AuthViewModel(repository = repo, clock = { fakeNowMillis }, isDebugBuild = false)
        runCurrent()

        vm.signIn("rider@awideg.ma", "strongpass1")
        runCurrent()

        assertEquals(AuthGateDestination.Login, vm.uiState.value.destination)
        assertEquals(AuthScreenError.NETWORK_ERROR, vm.uiState.value.error)
    }

    @Test
    fun `resendConfirmationEmail enforces 60 second cooldown before allowing next resend`() = runTest(testDispatcher) {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Unauthenticated,
            signInResult = RiderAuthResult.EmailNotConfirmed,
            resendResult = RiderAuthResult.Success(Unit)
        )
        val vm = AuthViewModel(repository = repo, clock = { fakeNowMillis }, isDebugBuild = false)
        runCurrent()

        vm.signIn("verify@awideg.ma", "strongpass1")
        runCurrent()
        assertTrue(vm.uiState.value.destination is AuthGateDestination.EmailVerificationPending)

        // First resend triggers cooldown
        vm.resendConfirmationEmail()
        runCurrent()
        assertEquals(1, repo.resendCalls)
        assertEquals(AuthInfoMessage.CONFIRMATION_EMAIL_RESENT, vm.uiState.value.infoMessageKey)
        assertEquals(60, vm.uiState.value.resendCooldownSeconds)

        // Attempt during cooldown must be ignored
        fakeNowMillis += 20_000L
        advanceTimeBy(20_000L)
        runCurrent()
        vm.resendConfirmationEmail()
        runCurrent()
        assertEquals(1, repo.resendCalls)
        assertEquals(40, vm.uiState.value.resendCooldownSeconds)

        // After 60s total, resend works again
        fakeNowMillis += 40_000L
        advanceTimeBy(40_000L)
        runCurrent()
        assertEquals(0, vm.uiState.value.resendCooldownSeconds)

        vm.resendConfirmationEmail()
        runCurrent()
        assertEquals(2, repo.resendCalls)
        assertEquals(60, vm.uiState.value.resendCooldownSeconds)

        // Cancel cooldown loop since fakeNowMillis is no longer advancing.
        vm.switchToLogin()
        runCurrent()
    }

    @Test
    fun `confirmEmailAndSignIn without in-memory credentials redirects to Login`() = runTest(testDispatcher) {
        val repo = FakeRiderAuthRepository(initialSession = RiderSessionState.Unauthenticated)
        val vm = AuthViewModel(repository = repo, clock = { fakeNowMillis }, isDebugBuild = false)
        runCurrent()

        vm.confirmEmailAndSignIn()
        runCurrent()

        assertEquals(AuthGateDestination.Login, vm.uiState.value.destination)
        assertEquals(AuthScreenError.SESSION_REQUIRED_FOR_CONFIRM, vm.uiState.value.error)
        assertEquals(0, repo.signInCalls)
    }
}
