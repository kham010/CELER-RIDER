package com.example.domain

import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class EarningsCalculatorTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private val point = LocationPoint(
        label = "Test",
        address = "Rabat",
        latitude = 34.0209,
        longitude = -6.8416,
        contactName = "Youssef"
    )

    private fun utcMillis(
        year: Int,
        month: Int, // Calendar.JANUARY .. Calendar.DECEMBER
        day: Int,
        hour: Int = 0,
        minute: Int = 0,
        second: Int = 0,
        millis: Int = 0
    ): Long = Calendar.getInstance(utc).apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, day)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, second)
        set(Calendar.MILLISECOND, millis)
    }.timeInMillis

    private fun delivery(
        id: String,
        completedAtMillis: Long,
        baseFeeCentimes: Long,
        tipCentimes: Long,
        paymentType: DeliveryPaymentType = DeliveryPaymentType.PREPAID,
        expectedCodCentimes: Long = 0L,
        reportedCashCollectedCentimes: Long? = if (paymentType == DeliveryPaymentType.PREPAID) 0L else null,
        codCollectionStatus: CodCollectionStatus = if (paymentType == DeliveryPaymentType.PREPAID) {
            CodCollectionStatus.NOT_APPLICABLE
        } else if (reportedCashCollectedCentimes != null) {
            CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
        } else {
            CodCollectionStatus.UNKNOWN_UNREPORTED
        }
    ) = CompletedDelivery(
        deliveryId = id,
        orderNumber = "AW-$id",
        pickupLocation = point,
        dropoffLocation = point,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        reportedCashCollectedCentimes = reportedCashCollectedCentimes,
        codCollectionStatus = codCollectionStatus,
        baseDeliveryFeeCentimes = baseFeeCentimes,
        tipCentimes = tipCentimes,
        distanceKm = 2.0,
        itemCount = 2,
        itemSummary = "2x Meal",
        acceptedAtMillis = completedAtMillis - 600_000L,
        completedAtMillis = completedAtMillis
    )

    @Test
    fun emptyHistory_returnsAllZeroBreakdowns() {
        val now = utcMillis(2026, Calendar.DECEMBER, 16, 14, 30)
        val summary = EarningsCalculator.calculateSummary(
            deliveries = emptyList(),
            referenceTimeMillis = now,
            timeZone = utc
        )

        assertEquals(0, summary.today.deliveryCount)
        assertEquals(0L, summary.today.baseFeesCentimes)
        assertEquals(0L, summary.today.tipsCentimes)
        assertEquals(0L, summary.today.totalEarningsCentimes)
        assertEquals(0L, summary.today.expectedCodCentimes)
        assertEquals(0L, summary.today.reportedCodCashCollectedCentimes)
        assertEquals(0, summary.today.codUnreportedCount)

        assertEquals(summary.today, summary.thisWeek)
        assertEquals(summary.today, summary.allTime)
    }

    @Test
    fun singleCodDelivery_separatesCodExpectedAndReportedFromRiderEarnings() {
        val now = utcMillis(2026, Calendar.DECEMBER, 16, 18, 0)
        val single = delivery(
            id = "1",
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 16, 12, 15),
            baseFeeCentimes = 1500L,
            tipCentimes = 550L,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 18000L,
            reportedCashCollectedCentimes = 18000L
        )

        val summary = EarningsCalculator.calculateSummary(
            deliveries = listOf(single),
            referenceTimeMillis = now,
            timeZone = utc
        )

        assertEquals(1, summary.today.deliveryCount)
        assertEquals(1500L, summary.today.baseFeesCentimes)
        assertEquals(550L, summary.today.tipsCentimes)
        assertEquals(2050L, summary.today.totalEarningsCentimes)
        assertEquals(18000L, summary.today.expectedCodCentimes)
        assertEquals(18000L, summary.today.reportedCodCashCollectedCentimes)
        assertEquals(0, summary.today.codUnreportedCount)

        assertEquals(summary.today, summary.thisWeek)
        assertEquals(summary.today, summary.allTime)
    }

    @Test
    fun unreportedCodDelivery_tracksExpectedCodAndUnreportedCountWithoutInventingCash() {
        val now = utcMillis(2026, Calendar.DECEMBER, 16, 18, 0)
        val unreported = delivery(
            id = "cod-unrep",
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 16, 12, 15),
            baseFeeCentimes = 1600L,
            tipCentimes = 400L,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 15000L,
            reportedCashCollectedCentimes = null,
            codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED
        )

        val summary = EarningsCalculator.calculateSummary(
            deliveries = listOf(unreported),
            referenceTimeMillis = now,
            timeZone = utc
        )

        assertEquals(1, summary.today.deliveryCount)
        assertEquals(2000L, summary.today.totalEarningsCentimes)
        assertEquals(15000L, summary.today.expectedCodCentimes)
        assertEquals(0L, summary.today.reportedCodCashCollectedCentimes)
        assertEquals(1, summary.today.codUnreportedCount)
    }

    @Test
    fun exactIntegerCentimeMath_eliminatesFloatingPointDrift() {
        val now = utcMillis(2026, Calendar.DECEMBER, 16, 18, 0)
        val d1 = delivery(
            id = "c1",
            completedAtMillis = now - 10_000L,
            baseFeeCentimes = 10L, // 0.10 MAD
            tipCentimes = 20L      // 0.20 MAD
        )
        val d2 = delivery(
            id = "c2",
            completedAtMillis = now - 5_000L,
            baseFeeCentimes = 1410L,
            tipCentimes = 320L
        )
        val summary = EarningsCalculator.calculateSummary(listOf(d1, d2), referenceTimeMillis = now, timeZone = utc)
        assertEquals(1420L, summary.today.baseFeesCentimes)
        assertEquals(340L, summary.today.tipsCentimes)
        assertEquals(1760L, summary.today.totalEarningsCentimes)
    }

    @Test
    fun multipleDeliveries_filtersTodayWeekAndAllTimeAndIgnoresCodForPrepaid() {
        // Reference: Wednesday, Dec 16, 2026 at 15:00 UTC
        // Week (Monday-start): Dec 14 00:00 .. Dec 21 00:00 UTC
        val refNow = utcMillis(2026, Calendar.DECEMBER, 16, 15, 0)

        val deliveries = listOf(
            // Today (Dec 16) - COD reported
            delivery(
                id = "t1",
                completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 16, 9, 30),
                baseFeeCentimes = 1410L,
                tipCentimes = 320L,
                paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                expectedCodCentimes = 12000L,
                reportedCashCollectedCentimes = 12000L
            ),
            // Today (Dec 16) - PREPAID (non-zero cod fields must be ignored for PREPAID)
            delivery(
                id = "t2",
                completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 16, 13, 45),
                baseFeeCentimes = 1620L,
                tipCentimes = 30L,
                paymentType = DeliveryPaymentType.PREPAID,
                expectedCodCentimes = 99900L,
                reportedCashCollectedCentimes = 99900L
            ),
            // Earlier this week (Monday Dec 14) - COD reported
            delivery(
                id = "w1",
                completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 14, 19, 0),
                baseFeeCentimes = 2000L,
                tipCentimes = 450L,
                paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                expectedCodCentimes = 8550L,
                reportedCashCollectedCentimes = 8550L
            ),
            // Previous week (Sunday Dec 13) - COD unreported
            delivery(
                id = "old1",
                completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 13, 21, 0),
                baseFeeCentimes = 2200L,
                tipCentimes = 500L,
                paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                expectedCodCentimes = 20000L,
                reportedCashCollectedCentimes = null,
                codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED
            )
        )

        val summary = EarningsCalculator.calculateSummary(
            deliveries = deliveries,
            referenceTimeMillis = refNow,
            timeZone = utc,
            firstDayOfWeek = Calendar.MONDAY
        )

        // Today: t1 + t2 -> base = 3030, tips = 350, total = 3380, cod = 12000
        assertEquals(2, summary.today.deliveryCount)
        assertEquals(3030L, summary.today.baseFeesCentimes)
        assertEquals(350L, summary.today.tipsCentimes)
        assertEquals(3380L, summary.today.totalEarningsCentimes)
        assertEquals(12000L, summary.today.expectedCodCentimes)
        assertEquals(12000L, summary.today.reportedCodCashCollectedCentimes)
        assertEquals(0, summary.today.codUnreportedCount)

        // This week: t1 + t2 + w1 -> base = 5030, tips = 800, total = 5830, cod = 20550
        assertEquals(3, summary.thisWeek.deliveryCount)
        assertEquals(5030L, summary.thisWeek.baseFeesCentimes)
        assertEquals(800L, summary.thisWeek.tipsCentimes)
        assertEquals(5830L, summary.thisWeek.totalEarningsCentimes)
        assertEquals(20550L, summary.thisWeek.expectedCodCentimes)
        assertEquals(20550L, summary.thisWeek.reportedCodCashCollectedCentimes)
        assertEquals(0, summary.thisWeek.codUnreportedCount)

        // All time: all 4 -> base = 7230, tips = 1300, total = 8530, expectedCod = 40550, reported = 20550, unreported = 1
        assertEquals(4, summary.allTime.deliveryCount)
        assertEquals(7230L, summary.allTime.baseFeesCentimes)
        assertEquals(1300L, summary.allTime.tipsCentimes)
        assertEquals(8530L, summary.allTime.totalEarningsCentimes)
        assertEquals(40550L, summary.allTime.expectedCodCentimes)
        assertEquals(20550L, summary.allTime.reportedCodCashCollectedCentimes)
        assertEquals(1, summary.allTime.codUnreportedCount)
    }

    @Test
    fun dateBoundaryConditions_respectMidnightAndMondayWeekStart() {
        // Reference: Monday, Dec 14, 2026 at 00:05:00.000 UTC
        val mondayMorning = utcMillis(2026, Calendar.DECEMBER, 14, 0, 5, 0, 0)

        val sundayLastMilli = delivery(
            id = "sun-end",
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 13, 23, 59, 59, 999),
            baseFeeCentimes = 1500L,
            tipCentimes = 200L
        )
        val mondayExactMidnight = delivery(
            id = "mon-start",
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 14, 0, 0, 0, 0),
            baseFeeCentimes = 1800L,
            tipCentimes = 300L
        )
        val tuesdayExactMidnight = delivery(
            id = "tue-start",
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 15, 0, 0, 0, 0),
            baseFeeCentimes = 2100L,
            tipCentimes = 400L
        )

        val summary = EarningsCalculator.calculateSummary(
            deliveries = listOf(sundayLastMilli, mondayExactMidnight, tuesdayExactMidnight),
            referenceTimeMillis = mondayMorning,
            timeZone = utc,
            firstDayOfWeek = Calendar.MONDAY
        )

        // Today is Monday Dec 14 [00:00:00.000, Dec 15 00:00:00.000) -> only mondayExactMidnight
        assertEquals(1, summary.today.deliveryCount)
        assertEquals(1800L, summary.today.baseFeesCentimes)
        assertEquals(300L, summary.today.tipsCentimes)
        assertEquals(2100L, summary.today.totalEarningsCentimes)

        // This week is [Mon Dec 14 00:00, Mon Dec 21 00:00) -> mondayExactMidnight + tuesdayExactMidnight
        assertEquals(2, summary.thisWeek.deliveryCount)
        assertEquals(3900L, summary.thisWeek.baseFeesCentimes)
        assertEquals(700L, summary.thisWeek.tipsCentimes)
        assertEquals(4600L, summary.thisWeek.totalEarningsCentimes)

        // All time includes Sunday as well
        assertEquals(3, summary.allTime.deliveryCount)
        assertEquals(5400L, summary.allTime.baseFeesCentimes)
        assertEquals(900L, summary.allTime.tipsCentimes)
        assertEquals(6300L, summary.allTime.totalEarningsCentimes)
    }
}
