package com.example.data.repository

import com.example.data.local.RiderDeliveryDao
import com.example.data.local.toCompletedDelivery
import com.example.data.model.CompletedDelivery
import com.example.data.model.EarningsSummary
import com.example.domain.EarningsCalculator
import com.example.domain.repository.RiderEarningsRepository
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class LocalRiderEarningsRepository(
    private val deliveryDao: RiderDeliveryDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZone: TimeZone = TimeZone.getDefault(),
    private val firstDayOfWeek: Int = Calendar.MONDAY
) : RiderEarningsRepository {

    override fun observeCompletedDeliveries(): Flow<List<CompletedDelivery>> =
        deliveryDao.observeCompletedDeliveries().map { entities ->
            entities.mapNotNull { it.toCompletedDelivery() }
        }

    override fun observeEarningsSummary(): Flow<EarningsSummary> =
        observeCompletedDeliveries().map { deliveries ->
            EarningsCalculator.calculateSummary(
                deliveries = deliveries,
                referenceTimeMillis = clock(),
                timeZone = timeZone,
                firstDayOfWeek = firstDayOfWeek
            )
        }

    override suspend fun getEarningsSummary(referenceTimeMillis: Long): EarningsSummary {
        val completed = deliveryDao.getCompletedDeliveries().mapNotNull { it.toCompletedDelivery() }
        return EarningsCalculator.calculateSummary(
            deliveries = completed,
            referenceTimeMillis = referenceTimeMillis,
            timeZone = timeZone,
            firstDayOfWeek = firstDayOfWeek
        )
    }
}
