package com.example.domain

import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.EarningsBreakdown
import com.example.data.model.EarningsSummary
import java.util.Calendar
import java.util.TimeZone

object EarningsCalculator {

    fun calculateBreakdown(deliveries: List<CompletedDelivery>): EarningsBreakdown {
        if (deliveries.isEmpty()) {
            return EarningsBreakdown()
        }

        var baseFeesCentimes = 0L
        var tipsCentimes = 0L
        var expectedCodCentimes = 0L
        var reportedCodCashCollectedCentimes = 0L
        var codUnreportedCount = 0

        for (delivery in deliveries) {
            baseFeesCentimes += delivery.baseDeliveryFeeCentimes
            tipsCentimes += delivery.tipCentimes
            if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                expectedCodCentimes += delivery.expectedCodCentimes
                val reported = delivery.reportedCashCollectedCentimes
                if (reported != null) {
                    reportedCodCashCollectedCentimes += reported
                } else {
                    codUnreportedCount += 1
                }
            }
        }

        val totalEarningsCentimes = baseFeesCentimes + tipsCentimes

        return EarningsBreakdown(
            deliveryCount = deliveries.size,
            baseFeesCentimes = baseFeesCentimes,
            tipsCentimes = tipsCentimes,
            totalEarningsCentimes = totalEarningsCentimes,
            expectedCodCentimes = expectedCodCentimes,
            reportedCodCashCollectedCentimes = reportedCodCashCollectedCentimes,
            codUnreportedCount = codUnreportedCount
        )
    }

    fun calculateSummary(
        deliveries: List<CompletedDelivery>,
        referenceTimeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
        firstDayOfWeek: Int = Calendar.MONDAY
    ): EarningsSummary {
        if (deliveries.isEmpty()) {
            return EarningsSummary()
        }

        val (todayStart, tomorrowStart) = dayBoundsMillis(referenceTimeMillis, timeZone)
        val (weekStart, nextWeekStart) = weekBoundsMillis(
            referenceTimeMillis = referenceTimeMillis,
            timeZone = timeZone,
            firstDayOfWeek = firstDayOfWeek
        )

        val todayDeliveries = deliveries.filter {
            it.completedAtMillis in todayStart until tomorrowStart
        }
        val weekDeliveries = deliveries.filter {
            it.completedAtMillis in weekStart until nextWeekStart
        }

        return EarningsSummary(
            today = calculateBreakdown(todayDeliveries),
            thisWeek = calculateBreakdown(weekDeliveries),
            allTime = calculateBreakdown(deliveries)
        )
    }

    private fun dayBoundsMillis(
        referenceTimeMillis: Long,
        timeZone: TimeZone
    ): Pair<Long, Long> {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = referenceTimeMillis
            resetTimeOfDay()
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 1)
        cal.resetTimeOfDay()
        val end = cal.timeInMillis
        return start to end
    }

    private fun weekBoundsMillis(
        referenceTimeMillis: Long,
        timeZone: TimeZone,
        firstDayOfWeek: Int
    ): Pair<Long, Long> {
        val cal = Calendar.getInstance(timeZone).apply {
            this.firstDayOfWeek = firstDayOfWeek
            timeInMillis = referenceTimeMillis
            resetTimeOfDay()
            val dayOfWeek = get(Calendar.DAY_OF_WEEK)
            val daysSinceStart = (dayOfWeek - firstDayOfWeek + 7) % 7
            add(Calendar.DAY_OF_MONTH, -daysSinceStart)
            resetTimeOfDay()
        }
        val weekStart = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 7)
        cal.resetTimeOfDay()
        val nextWeekStart = cal.timeInMillis
        return weekStart to nextWeekStart
    }

    private fun Calendar.resetTimeOfDay() {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
}
