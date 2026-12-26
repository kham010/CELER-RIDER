package com.example.data.dispatch

import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.network.RiderApiClient
import com.example.data.network.RiderApiResult
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.DispatchGateway
import com.example.domain.dispatch.DispatchResult
import com.example.domain.dispatch.ServerActiveDeliverySnapshot
import com.example.domain.dispatch.ServerOfferSnapshot
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject

/**
 * HTTP v1 adapter for the existing dispatch domain contract.
 * The offers endpoint is snake_case and enveloped; active-delivery RPC payloads retain
 * the platform's established camelCase DTO shape.
 */
class RiderHttpDispatchGateway(
    private val api: RiderApiClient
) : DispatchGateway {

    override suspend fun getCurrentOffer(): DispatchResult<ServerOfferSnapshot?> =
        when (val result = api.listOffers()) {
            is RiderApiResult.Failure -> result.toDispatchFailure()
            is RiderApiResult.Success -> runCatching {
                val offers = result.value.optJSONArray("offers")
                    ?: throw IllegalArgumentException("Missing offers array.")
                val serverNow = parseIsoEpochMillis(result.value.getString("server_now"))
                val first = offers.optJSONObject(0)
                first?.let { ServerOfferSnapshot(it.toOffer(), serverNow) }
            }.fold(
                onSuccess = { DispatchResult.Success(it) },
                onFailure = { DispatchResult.Failure(DispatchError.UNKNOWN) }
            )
        }

    override suspend fun acceptOffer(offerId: String): DispatchResult<ServerActiveDeliverySnapshot> =
        when (val result = api.acceptOffer(offerId)) {
            is RiderApiResult.Failure -> result.toDispatchFailure()
            is RiderApiResult.Success -> parseActive(result.value)
        }

    override suspend fun declineOffer(offerId: String): DispatchResult<Unit> =
        when (val result = api.declineOffer(offerId)) {
            is RiderApiResult.Failure -> result.toDispatchFailure()
            is RiderApiResult.Success -> DispatchResult.Success(Unit)
        }

    override suspend fun advanceDeliveryStage(
        deliveryId: String,
        targetStage: DeliveryStage
    ): DispatchResult<ServerActiveDeliverySnapshot> {
        val arrivalStage = when (targetStage) {
            DeliveryStage.ARRIVED_AT_PICKUP -> RiderApiClient.ArrivalStage.ARRIVED_AT_PICKUP
            DeliveryStage.ARRIVED_AT_DROPOFF -> RiderApiClient.ArrivalStage.ARRIVED_AT_DROPOFF
            else -> return DispatchResult.Failure(DispatchError.INVALID_TRANSITION)
        }
        return when (val result = api.confirmArrival(deliveryId, arrivalStage)) {
            is RiderApiResult.Failure -> result.toDispatchFailure()
            is RiderApiResult.Success -> parseActive(result.value)
        }
    }

    override suspend fun getActiveDelivery(): DispatchResult<ServerActiveDeliverySnapshot?> =
        when (val result = api.getActiveDelivery()) {
            is RiderApiResult.Failure -> result.toDispatchFailure()
            is RiderApiResult.Success -> runCatching {
                if (!result.value.has("delivery")) {
                    throw IllegalArgumentException("Missing delivery envelope.")
                }
                val delivery = result.value.optJSONObject("delivery")
                delivery?.let { parseActiveDeliverySnapshot(it.toString()) }
            }.fold(
                onSuccess = { DispatchResult.Success(it) },
                onFailure = { DispatchResult.Failure(DispatchError.UNKNOWN) }
            )
        }

    private fun parseActive(value: JSONObject): DispatchResult<ServerActiveDeliverySnapshot> =
        runCatching { parseActiveDeliverySnapshot(value.toString()) }
            .fold(
                onSuccess = { DispatchResult.Success(it) },
                onFailure = { DispatchResult.Failure(DispatchError.UNKNOWN) }
            )

    private fun JSONObject.toOffer(): DeliveryOffer {
        val payment = parseDispatchPaymentType(getString("payment_type"))
        val pickup = LocationPoint(
            label = optString("pickup_label"),
            address = optString("pickup_address"),
            latitude = getDouble("pickup_lat"),
            longitude = getDouble("pickup_lng"),
            contactName = optString("pickup_contact_name"),
            contactPhone = optionalString("pickup_contact_phone")
        )
        val dropoff = LocationPoint(
            label = optString("dropoff_label"),
            address = optString("dropoff_address"),
            latitude = getDouble("dropoff_lat"),
            longitude = getDouble("dropoff_lng"),
            contactName = optString("dropoff_contact_name"),
            contactPhone = optionalString("dropoff_contact_phone")
        )
        return DeliveryOffer(
            offerId = getString("offer_id"),
            orderNumber = getString("order_number"),
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            pickupEtaMinutes = optInt("pickup_eta_minutes"),
            estimatedTripMinutes = optInt("estimated_trip_minutes"),
            distanceKm = optDouble("distance_km"),
            baseDeliveryFeeCentimes = optLong("delivery_fee_centimes"),
            estimatedTipCentimes = optLong("tip_centimes"),
            paymentType = payment,
            expectedCodCentimes = if (payment == DeliveryPaymentType.CASH_ON_DELIVERY) optLong("expected_cod_centimes") else 0L,
            itemCount = optInt("item_count"),
            itemSummary = optString("item_summary"),
            createdAtMillis = parseIsoEpochMillis(getString("created_at")),
            expiresAtMillis = parseIsoEpochMillis(getString("expires_at")),
            deliveryNotes = optionalString("delivery_notes")
        )
    }

    private fun parseIsoEpochMillis(raw: String): Long {
        val normalized = raw.replace(
            Regex("""\\.(\\d{1,3})\\d*(?=Z|[+-]\\d{2}:\\d{2}$)""")
        ) { match -> "." + match.groupValues[1].padEnd(3, '0') }
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX")
        for (pattern in patterns) {
            val formatter = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val position = ParsePosition(0)
            val parsed = formatter.parse(normalized, position)
            if (parsed != null && position.index == normalized.length) return parsed.time
        }
        throw IllegalArgumentException("Invalid server timestamp.")
    }

    private fun JSONObject.optionalString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun RiderApiResult.Failure.toDispatchFailure(): DispatchResult.Failure {
        val mapped = when {
            statusCode == 401 -> DispatchError.UNAUTHENTICATED
            statusCode == 403 -> DispatchError.RIDER_NOT_ACTIVE
            else -> mapDispatchErrorText(message)
        }
        return DispatchResult.Failure(mapped)
    }
}
