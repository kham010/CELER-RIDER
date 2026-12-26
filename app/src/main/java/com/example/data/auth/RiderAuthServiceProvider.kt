package com.example.data.auth

import androidx.annotation.VisibleForTesting
import com.example.domain.auth.RiderAuthRepository
import io.github.jan.supabase.SupabaseClient

/**
 * Provides the shared [RiderAuthRepository] instance with a clean test override hook so
 * unit/Robolectric tests never hit the live Supabase backend.
 */
object RiderAuthServiceProvider {

    @Volatile
    private var defaultRepository: RiderAuthRepository? = null

    @Volatile
    private var testingOverride: RiderAuthRepository? = null

    private val lock = Any()

    fun getRepository(): RiderAuthRepository {
        testingOverride?.let { return it }
        defaultRepository?.let { return it }
        return synchronized(lock) {
            testingOverride ?: defaultRepository ?: SupabaseRiderAuthRepository().also {
                defaultRepository = it
            }
        }
    }

    internal fun getSupabaseAuthRepositoryOrNull(): SupabaseRiderAuthRepository? {
        if (testingOverride != null) return null
        return (defaultRepository ?: getRepository()) as? SupabaseRiderAuthRepository
    }

    internal fun getSharedSupabaseClientOrNull(): SupabaseClient? {
        if (testingOverride != null) return null
        val repo = defaultRepository as? SupabaseRiderAuthRepository ?: return null
        return repo.supabaseClient
    }

    @VisibleForTesting
    fun setRepositoryForTesting(repository: RiderAuthRepository?) {
        testingOverride = repository
    }

    @VisibleForTesting
    fun resetForTesting() {
        testingOverride = null
    }
}
