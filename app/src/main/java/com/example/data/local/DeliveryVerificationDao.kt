package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DeliveryVerificationDao {

    @Query("SELECT * FROM delivery_verifications WHERE deliveryId = :deliveryId LIMIT 1")
    fun observeByDeliveryId(deliveryId: String): Flow<DeliveryVerificationEntity?>

    @Query("SELECT * FROM delivery_verifications WHERE deliveryId = :deliveryId LIMIT 1")
    suspend fun getByDeliveryId(deliveryId: String): DeliveryVerificationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DeliveryVerificationEntity)

    @Query("DELETE FROM delivery_verifications WHERE deliveryId = :deliveryId")
    suspend fun deleteByDeliveryId(deliveryId: String)
}
