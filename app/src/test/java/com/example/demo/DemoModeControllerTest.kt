package com.example.demo

import com.example.data.demo.DemoModeController
import com.example.domain.verification.UnwiredBackendVerificationGateway
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/** Production behavior: simulation fixtures and local-success verification are not shipped. */
class DemoModeControllerTest {
    @Test
    fun productionDefaultsExposeNoSimulationOffersAndUseUnwiredGateway() = runBlocking {
        assertTrue(
            DemoModeController.createOffersForOnlineIdle(
                nowMillis = 1_000_000L,
                demoEnabled = true
            ).isEmpty()
        )
        val gateway = DemoModeController.createSwitchableGateway(
            isOnlineProvider = { true },
            isDemoEnabledProvider = { true }
        )
        assertTrue(gateway is UnwiredBackendVerificationGateway)
    }

    @Test
    fun explicitProductionGuardBlocksSimulationEvenWhenRequested() {
        assertTrue(
            DemoModeController.createOffersForOnlineIdle(
                nowMillis = 1_000_000L,
                demoEnabled = true,
                allowDemoMode = false
            ).isEmpty()
        )
    }
}
