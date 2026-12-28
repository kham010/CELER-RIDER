package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.CodCollectionStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface RiderDeliveryDao {

    @Query(
        """
        SELECT * FROM rider_deliveries
        WHERE stage NOT IN ('DELIVERED', 'CANCELLED')
        ORDER BY acceptedAtMillis DESC
        LIMIT 1
        """
    )
    fun observeActiveDelivery(): Flow<RiderDeliveryEntity?>

    @Query(
        """
        SELECT * FROM rider_deliveries
        WHERE stage NOT IN ('DELIVERED', 'CANCELLED')
        ORDER BY acceptedAtMillis DESC
        LIMIT 1
        """
    )
    suspend fun getActiveDelivery(): RiderDeliveryEntity?

    @Query(
        """
        SELECT COUNT(*) FROM rider_deliveries
        WHERE stage NOT IN ('DELIVERED', 'CANCELLED')
        """
    )
    suspend fun countActiveDeliveries(): Int

    @Query(
        """
        SELECT * FROM rider_deliveries
        WHERE stage = 'DELIVERED'
        ORDER BY completedAtMillis DESC
        """
    )
    fun observeCompletedDeliveries(): Flow<List<RiderDeliveryEntity>>

    @Query(
        """
        SELECT * FROM rider_deliveries
        WHERE stage = 'DELIVERED'
        ORDER BY completedAtMillis DESC
        """
    )
    suspend fun getCompletedDeliveries(): List<RiderDeliveryEntity>

    @Query(
        """
        SELECT * FROM rider_deliveries
        WHERE stage = 'CANCELLED'
        ORDER BY cancelledAtMillis DESC
        """
    )
    fun observeCancelledDeliveries(): Flow<List<RiderDeliveryEntity>>

    @Query("SELECT * FROM rider_deliveries WHERE orderNumber IN (:orderNumbers)")
    suspend fun getByOrderNumbers(orderNumbers: List<String>): List<RiderDeliveryEntity>

    @Query("DELETE FROM rider_deliveries WHERE deliveryId = :deliveryId")
    suspend fun deleteByDeliveryId(deliveryId: String)

    @Query("SELECT * FROM rider_deliveries WHERE deliveryId = :deliveryId LIMIT 1")
    suspend fun getDeliveryById(deliveryId: String): RiderDeliveryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDelivery(delivery: RiderDeliveryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDelivery(delivery: RiderDeliveryEntity)

    @Update
    suspend fun updateDelivery(delivery: RiderDeliveryEntity)

    @Query(
        """
        UPDATE rider_deliveries
        SET stage = :stage,
            completedAtMillis = CASE WHEN :stage = 'DELIVERED' THEN :serverNowMillis ELSE completedAtMillis END,
            cancelledAtMillis = CASE WHEN :stage = 'CANCELLED' THEN :serverNowMillis ELSE cancelledAtMillis END
        WHERE deliveryId = :deliveryId AND stage = 'ARRIVED_AT_DROPOFF'
        """
    )
    suspend fun applyServerExceptionalResolution(
        deliveryId: String,
        stage: com.example.data.model.DeliveryStage,
        serverNowMillis: Long
    ): Int

    @Query(
        """
        UPDATE rider_deliveries
        SET reportedCashCollectedCentimes = :amountCentimes,
            codCollectionStatus = :status
        WHERE deliveryId = :deliveryId
        """
    )
    suspend fun updateCodCashCollected(
        deliveryId: String,
        amountCentimes: Long,
        status: CodCollectionStatus
    ): Int
}
