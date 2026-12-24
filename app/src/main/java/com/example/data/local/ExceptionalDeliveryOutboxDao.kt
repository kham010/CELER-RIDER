package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExceptionalDeliveryOutboxDao {

    @Query("SELECT * FROM exceptional_delivery_outbox WHERE syncStatus = 'PENDING_SYNC' ORDER BY createdAtMillis ASC")
    fun observePendingOutbox(): Flow<List<ExceptionalDeliveryOutboxEntity>>

    @Query("SELECT * FROM exceptional_delivery_outbox WHERE syncStatus = 'PENDING_SYNC' ORDER BY createdAtMillis ASC")
    suspend fun getPendingOutbox(): List<ExceptionalDeliveryOutboxEntity>

    @Query("SELECT * FROM exceptional_delivery_outbox WHERE deliveryId = :deliveryId LIMIT 1")
    fun observeByDeliveryId(deliveryId: String): Flow<ExceptionalDeliveryOutboxEntity?>

    @Query("SELECT * FROM exceptional_delivery_outbox WHERE deliveryId = :deliveryId LIMIT 1")
    suspend fun getByDeliveryId(deliveryId: String): ExceptionalDeliveryOutboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ExceptionalDeliveryOutboxEntity)

    @Query("DELETE FROM exceptional_delivery_outbox WHERE deliveryId = :deliveryId")
    suspend fun deleteByDeliveryId(deliveryId: String)
}
