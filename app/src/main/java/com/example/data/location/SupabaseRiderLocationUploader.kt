package com.example.data.location

import android.util.Log
import com.example.data.auth.RiderAuthServiceProvider
import com.example.domain.location.RiderLocationUploader
import com.example.domain.location.TrackingLocationFix
import com.example.domain.location.TrackingUploadResult
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Supabase PostgREST RPC uploader for live rider location.
 * Never logs coordinates, user IDs, or tokens.
 */
class SupabaseRiderLocationUploader(
    private val clientProvider: () -> SupabaseClient? = {
        RiderAuthServiceProvider.getSharedSupabaseClientOrNull()
    }
) : RiderLocationUploader {

    override suspend fun reportLocation(fix: TrackingLocationFix): TrackingUploadResult {
        val client = clientProvider() ?: return TrackingUploadResult.Unauthenticated
        val hasSession = client.auth.currentSessionOrNull() != null
        if (!hasSession) {
            return TrackingUploadResult.Unauthenticated
        }

        val params = buildJsonObject {
            put("p_lat", fix.latitude)
            put("p_lng", fix.longitude)
            val accuracy = fix.accuracyMeters
            if (accuracy != null && accuracy.isFinite()) put("p_accuracy", accuracy) else put("p_accuracy", JsonNull)
            val heading = fix.bearingDegrees
            if (heading != null && heading.isFinite()) put("p_heading", heading) else put("p_heading", JsonNull)
            val speed = fix.speedMps
            if (speed != null && speed.isFinite()) put("p_speed", speed) else put("p_speed", JsonNull)
            put("p_recorded_at", formatIso8601Utc(fix.recordedAtMillis))
        }

        return try {
            client.postgrest.rpc(REPORT_LOCATION_RPC, params)
            TrackingUploadResult.Success
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val mapped = mapThrowable(t)
            Log.w(TAG, "report_rider_location failed: ${mapped::class.java.simpleName}")
            mapped
        }
    }

    override suspend fun clearMyLocation(): TrackingUploadResult {
        val client = clientProvider() ?: return TrackingUploadResult.Unauthenticated
        val hasSession = client.auth.currentSessionOrNull() != null
        if (!hasSession) {
            return TrackingUploadResult.Unauthenticated
        }

        return try {
            client.postgrest.rpc(CLEAR_LOCATION_RPC)
            TrackingUploadResult.Success
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val mapped = mapThrowable(t)
            Log.w(TAG, "clear_my_location failed: ${mapped::class.java.simpleName}")
            mapped
        }
    }

    internal fun mapThrowable(throwable: Throwable): TrackingUploadResult {
        if (throwable is HttpRequestException || throwable is IOException) {
            return TrackingUploadResult.NetworkError
        }
        val text = when (throwable) {
            is RestException -> listOfNotNull(throwable.error, throwable.description, throwable.message)
                .joinToString(" ")
            else -> throwable.message.orEmpty()
        }.lowercase(Locale.US)

        return when {
            "not_active" in text -> TrackingUploadResult.NotActive
            "unauthenticated" in text -> TrackingUploadResult.Unauthenticated
            "stale_or_future_timestamp" in text -> TrackingUploadResult.StaleOrFutureTimestamp
            "invalid_coordinates" in text -> TrackingUploadResult.InvalidCoordinates
            "unable to resolve host" in text ||
                "failed to connect" in text ||
                "timeout" in text ||
                "network" in text -> TrackingUploadResult.NetworkError
            else -> TrackingUploadResult.UnknownError(safeCode = throwable::class.java.simpleName)
        }
    }

    companion object {
        private const val TAG = "RiderLocationUploader"
        const val REPORT_LOCATION_RPC = "report_rider_location"
        const val CLEAR_LOCATION_RPC = "clear_my_location"

        fun formatIso8601Utc(epochMillis: Long): String {
            val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            formatter.timeZone = TimeZone.getTimeZone("UTC")
            return formatter.format(Date(epochMillis))
        }
    }
}
