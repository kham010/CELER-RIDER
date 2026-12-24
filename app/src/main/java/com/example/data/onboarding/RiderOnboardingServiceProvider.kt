package com.example.data.onboarding

import androidx.annotation.VisibleForTesting
import com.example.domain.onboarding.RiderOnboardingRepository

/**
 * Provides the shared [RiderOnboardingRepository] with a clean testing override hook so
 * unit/Robolectric tests never make live network calls.
 */
object RiderOnboardingServiceProvider {

    @Volatile
    private var defaultRepository: RiderOnboardingRepository? = null

    @Volatile
    private var testingOverride: RiderOnboardingRepository? = null

    private val lock = Any()

    fun getRepository(): RiderOnboardingRepository {
        testingOverride?.let { return it }
        defaultRepository?.let { return it }
        return synchronized(lock) {
            testingOverride ?: defaultRepository ?: SupabaseRiderOnboardingRepository().also {
                defaultRepository = it
            }
        }
    }

    @VisibleForTesting
    fun setRepositoryForTesting(repository: RiderOnboardingRepository?) {
        testingOverride = repository
    }

    @VisibleForTesting
    fun resetForTesting() {
        testingOverride = null
    }
}
