package com.example.data.dispatch

import com.example.data.model.DeliveryStage
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.DispatchGateway
import com.example.domain.dispatch.DispatchRealtimeSource
import com.example.domain.dispatch.DispatchResult
import com.example.domain.dispatch.ServerActiveDeliverySnapshot
import com.example.domain.dispatch.ServerOfferSnapshot
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Supabase Postgrest RPC implementation of [DispatchGateway].
 *
 * Security & privacy: never logs coordinates, addresses, phone numbers, IDs, or tokens.
 */
class SupabaseDispatchGateway(
    private val clientProvider: () -> SupabaseClient?
) : DispatchGateway {

    override suspend fun getCurrentOffer(): DispatchResult<ServerOfferSnapshot?> {
        val client = clientProvider() ?: return DispatchResult.Failure(DispatchError.UNAUTHENTICATED)
        return runRpc {
            val result = client.postgrest.rpc(RPC_GET_CURRENT_OFFER)
            parseNullableOfferSnapshot(result.data)
        }
    }

    override suspend fun acceptOffer(offerId: String): DispatchResult<ServerActiveDeliverySnapshot> {
        val client = clientProvider() ?: return DispatchResult.Failure(DispatchError.UNAUTHENTICATED)
        return runRpc {
            val params = buildJsonObject {
                put("p_offer_id", offerId)
            }
            val result = client.postgrest.rpc(RPC_ACCEPT_OFFER, params)
            parseActiveDeliverySnapshot(result.data)
        }
    }

    override suspend fun declineOffer(offerId: String): DispatchResult<Unit> {
        val client = clientProvider() ?: return DispatchResult.Failure(DispatchError.UNAUTHENTICATED)
        return runRpc {
            val params = buildJsonObject {
                put("p_offer_id", offerId)
            }
            client.postgrest.rpc(RPC_DECLINE_OFFER, params)
            Unit
        }
    }

    override suspend fun advanceDeliveryStage(
        deliveryId: String,
        targetStage: DeliveryStage
    ): DispatchResult<ServerActiveDeliverySnapshot> {
        if (targetStage == DeliveryStage.DELIVERED || targetStage == DeliveryStage.CANCELLED) {
            return DispatchResult.Failure(DispatchError.INVALID_TRANSITION)
        }
        val client = clientProvider() ?: return DispatchResult.Failure(DispatchError.UNAUTHENTICATED)
        return runRpc {
            val params = buildJsonObject {
                put("p_delivery_id", deliveryId)
                put("p_to", targetStage.name)
            }
            val result = client.postgrest.rpc(RPC_ADVANCE_DELIVERY_STAGE, params)
            parseActiveDeliverySnapshot(result.data)
        }
    }

    override suspend fun getActiveDelivery(): DispatchResult<ServerActiveDeliverySnapshot?> {
        val client = clientProvider() ?: return DispatchResult.Failure(DispatchError.UNAUTHENTICATED)
        return runRpc {
            val result = client.postgrest.rpc(RPC_GET_ACTIVE_DELIVERY)
            parseNullableActiveDeliverySnapshot(result.data)
        }
    }

    private inline fun <T> runRpc(block: () -> T): DispatchResult<T> = try {
        DispatchResult.Success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: HttpRequestException) {
        DispatchResult.Failure(DispatchError.NETWORK)
    } catch (rest: RestException) {
        DispatchResult.Failure(mapDispatchErrorText(rest.error + " " + rest.description + " " + rest.message))
    } catch (t: Throwable) {
        DispatchResult.Failure(mapDispatchThrowable(t))
    }

    companion object {
        const val RPC_GET_CURRENT_OFFER = "get_current_offer"
        const val RPC_ACCEPT_OFFER = "accept_offer"
        const val RPC_DECLINE_OFFER = "decline_offer"
        const val RPC_ADVANCE_DELIVERY_STAGE = "advance_delivery_stage"
        const val RPC_GET_ACTIVE_DELIVERY = "get_active_delivery"
    }
}

/**
 * Subscribes to `public.delivery_offers` changes for the signed-in rider.
 * Row payloads are intentionally ignored: every change emits [Unit] to trigger `get_current_offer()`.
 */
class SupabaseDispatchRealtimeSource(
    private val clientProvider: () -> SupabaseClient?
) : DispatchRealtimeSource {

    override fun observeOfferChanges(riderId: String): Flow<Unit> {
        if (riderId.isBlank()) return emptyFlow()
        val client = clientProvider() ?: return emptyFlow()
        return channelFlow {
            val channel = client.channel("rider-delivery-offers")
            val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                table = DELIVERY_OFFERS_TABLE
                filter("rider_id", FilterOperator.EQ, riderId)
            }
            try {
                channel.subscribe()
                changes.collect {
                    trySend(Unit)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Polling fallback remains active when Realtime is temporarily unavailable.
            } finally {
                withContext(NonCancellable) {
                    runCatching { channel.unsubscribe() }
                    runCatching { client.realtime.removeChannel(channel) }
                }
            }
        }
    }

    companion object {
        private const val DELIVERY_OFFERS_TABLE = "delivery_offers"
    }
}
