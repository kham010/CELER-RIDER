package com.example.data.auth

import com.example.data.network.RiderAccessTokenProvider

/**
 * Bridges the existing Supabase Auth session to CELER HTTP v1.
 * Supabase Auth remains responsible for secure session persistence and token refresh.
 */
class SupabaseRiderAccessTokenProvider(
    private val authRepository: SupabaseRiderAuthRepository
) : RiderAccessTokenProvider {
    override suspend fun accessToken(): String? =
        authRepository.currentAccessTokenOrNull()
}
