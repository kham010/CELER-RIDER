package com.example.i18n

import com.example.data.model.DeliveryStage
import com.example.data.model.RiderAvailability
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderCoordinates
import com.example.domain.location.RiderLocationState
import com.example.ui.viewmodel.RiderActionError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiderStringsLocalizationTest {

    @Test
    fun allLanguages_provideCompleteNonBlankRiderTranslations() {
        val fr = riderStringsFor(AppLanguage.FR)
        val en = riderStringsFor(AppLanguage.EN)
        val ar = riderStringsFor(AppLanguage.AR)

        assertFalse(AppLanguage.FR.isRtl)
        assertFalse(AppLanguage.EN.isRtl)
        assertTrue(AppLanguage.AR.isRtl)

        for (lang in AppLanguage.entries) {
            val s = riderStringsFor(lang)

            for (availability in RiderAvailability.entries) {
                assertTrue(
                    "Blank availabilityLabel for $lang / $availability",
                    s.availabilityLabel(availability).isNotBlank()
                )
            }
            for (stage in DeliveryStage.entries) {
                assertTrue(
                    "Blank deliveryStageLabel for $lang / $stage",
                    s.deliveryStageLabel(stage).isNotBlank()
                )
            }
            for (error in RiderActionError.entries) {
                assertTrue(
                    "Blank actionErrorMessage for $lang / $error",
                    s.actionErrorMessage(error).isNotBlank()
                )
            }

            assertTrue(s.pendingOfferLabel.isNotBlank())
            assertTrue(s.noOfferAvailable.isNotBlank())
            assertTrue(s.activeDeliveryLabel.isNotBlank())
            assertTrue(s.completedDeliveryLabel.isNotBlank())
            assertTrue(s.loadingLabel.isNotBlank())
            assertTrue(s.homeGreetingPrefix.isNotBlank())
            assertTrue(s.riderRoleBadge.isNotBlank())
            assertTrue(s.connectedLabel.isNotBlank())
            assertTrue(s.offlineNetworkLabel.isNotBlank())
            assertTrue(s.openProfileContentDescription.isNotBlank())
            assertTrue(s.availabilitySectionTitle.isNotBlank())
            assertTrue(s.goOnlineAction.isNotBlank())
            assertTrue(s.goOfflineAction.isNotBlank())
            assertTrue(s.waitingForOffersHint.isNotBlank())
            assertTrue(s.goOnlineToReceiveOffersHint.isNotBlank())
            assertTrue(s.pickupLabel.isNotBlank())
            assertTrue(s.dropoffLabel.isNotBlank())
            assertTrue(s.pickupEtaLabel.isNotBlank())
            assertTrue(s.tripDurationLabel.isNotBlank())
            assertTrue(s.distanceLabel.isNotBlank())
            assertTrue(s.minutesUnit.isNotBlank())
            assertTrue(s.kmUnit.isNotBlank())
            assertTrue(s.baseFeeLabel.isNotBlank())
            assertTrue(s.estimatedTipLabel.isNotBlank())
            assertTrue(s.estimatedEarningsLabel.isNotBlank())
            assertTrue(s.paymentPrepaidLabel.isNotBlank())
            assertTrue(s.paymentCodLabel.isNotBlank())
            assertTrue(s.codCashToCollectLabel.isNotBlank())
            assertTrue(s.itemsCountLabel.isNotBlank())
            assertTrue(s.notesLabel.isNotBlank())
            assertTrue(s.acceptOfferAction.isNotBlank())
            assertTrue(s.declineOfferAction.isNotBlank())
            assertTrue(s.offerExpiredStatus.isNotBlank())
            assertTrue(s.refreshOfferAction.isNotBlank())
            assertTrue(s.todayPerformanceTitle.isNotBlank())
            assertTrue(s.todayDeliveriesLabel.isNotBlank())
            assertTrue(s.todayTotalEarningsLabel.isNotBlank())
            assertTrue(s.todayBaseFeesLabel.isNotBlank())
            assertTrue(s.todayTipsLabel.isNotBlank())
            assertTrue(s.todayEmptyHint.isNotBlank())
            assertTrue(s.locationSectionLabel.isNotBlank())
            assertTrue(s.dismissLabel.isNotBlank())
            assertTrue(s.deliveriesWorkspaceTitle.isNotBlank())
            assertTrue(s.deliveryProgressTitle.isNotBlank())
            assertTrue(s.acceptedAtLabel.isNotBlank())
            assertTrue(s.arrivedAtPickupAtLabel.isNotBlank())
            assertTrue(s.pickedUpAtLabel.isNotBlank())
            assertTrue(s.arrivedAtDropoffAtLabel.isNotBlank())
            assertTrue(s.completedAtLabel.isNotBlank())
            assertTrue(s.paymentInfoTitle.isNotBlank())
            assertTrue(s.itemsAndNotesTitle.isNotBlank())
            assertTrue(s.riderEarningsLabel.isNotBlank())
            assertTrue(s.openMapsAction.isNotBlank())
            assertTrue(s.callContactAction.isNotBlank())
            assertTrue(s.noMapsAppAvailable.isNotBlank())
            assertTrue(s.noActiveDeliveryTitle.isNotBlank())
            assertTrue(s.noActiveDeliverySubtitle.isNotBlank())
            assertTrue(s.backToHomeAction.isNotBlank())
            assertTrue(s.completedDeliveriesTitle.isNotBlank())
            assertTrue(s.emptyHistoryTitle.isNotBlank())
            assertTrue(s.emptyHistorySubtitle.isNotBlank())
            assertTrue(s.collectedCodLabel.isNotBlank())
            assertTrue(s.earningsTitle.isNotBlank())
            assertTrue(s.earningsSubtitle.isNotBlank())
            assertTrue(s.refreshEarningsAction.isNotBlank())
            assertTrue(s.periodToday.isNotBlank())
            assertTrue(s.periodThisWeek.isNotBlank())
            assertTrue(s.periodAllTime.isNotBlank())
            assertTrue(s.totalEarningsLabel.isNotBlank())
            assertTrue(s.completedDeliveriesCountLabel.isNotBlank())
            assertTrue(s.financialBreakdownTitle.isNotBlank())
            assertTrue(s.codCollectedTitle.isNotBlank())
            assertTrue(s.codExplanationText.isNotBlank())
            assertTrue(s.deliveryLedgerTitle.isNotBlank())
            assertTrue(s.deliveryLedgerPeriodNote.isNotBlank())
            assertTrue(s.earningsCompositionLabel.isNotBlank())
            assertTrue(s.emptyEarningsPeriodHint.isNotBlank())
            assertTrue(s.verificationErrorPendingConflict.isNotBlank())
            assertTrue(s.recordOfflineExceptionAction.isNotBlank())
            assertTrue(s.exceptionalActiveLockNotice.isNotBlank())
            for (reason in com.example.domain.verification.ExceptionalDeliveryReason.entries) {
                assertTrue(
                    "Blank exceptionalReasonLabel for $lang / $reason",
                    s.exceptionalReasonLabel(reason).isNotBlank()
                )
            }
            assertTrue(s.codUnreportedLabel.isNotBlank())
            assertTrue(s.codExpectedLabel.isNotBlank())
            assertTrue(s.codUnreportedCountPrefix.isNotBlank())
            assertTrue(s.exceptionalOutboxPendingBadge.isNotBlank())
            assertTrue(s.exceptionalOutboxSyncedBadge.isNotBlank())
            assertTrue(s.exceptionalOutboxRetryAction.isNotBlank())
            assertTrue(s.exceptionalOutboxPendingHint.isNotBlank())
            assertTrue(s.exceptionalOutboxPendingServerErrorHint.isNotBlank())
            assertTrue(s.exceptionalOutboxSyncedHint.isNotBlank())
            assertTrue(s.serverOutcomeConflictBadge.isNotBlank())
            assertTrue(s.serverOutcomeConflictTitle.isNotBlank())
            assertTrue(s.serverOutcomeConflictBody.isNotBlank())

            val shared = sharedUiStringsFor(lang)
            assertTrue(shared.localProfileUnsetName.isNotBlank())
            assertTrue(shared.localProfileLocalOnlyNote.isNotBlank())
            assertTrue(shared.localProfilePhoneHint.isNotBlank())

            for (stage in DeliveryStage.entries) {
                val actionLabel = s.nextStageActionLabel(stage)
                if (stage.isTerminal) {
                    assertEquals(null, actionLabel)
                } else {
                    assertTrue(
                        "Blank nextStageActionLabel for $lang / $stage",
                        !actionLabel.isNullOrBlank()
                    )
                }
            }

            assertTrue(
                s.locationStatusMessage(RiderLocationState.PermissionMissing).isNotBlank()
            )
            assertTrue(
                s.locationStatusMessage(RiderLocationState.Unavailable).isNotBlank()
            )
            assertTrue(
                s.locationStatusMessage(
                    RiderLocationState.Available(
                        coordinates = RiderCoordinates(33.59, -7.62),
                        permissionStatus = LocationPermissionStatus(true, true)
                    )
                ).isNotBlank()
            )
        }

        // Distinct translations across languages
        assertNotEquals(fr.availabilityOffline, en.availabilityOffline)
        assertNotEquals(fr.availabilityOffline, ar.availabilityOffline)
        assertNotEquals(en.errorOfferExpired, ar.errorOfferExpired)
        assertNotEquals(fr.goOnlineAction, en.goOnlineAction)
        assertNotEquals(en.goOnlineAction, ar.goOnlineAction)
        assertEquals("Hors ligne", fr.availabilityLabel(RiderAvailability.OFFLINE))
        assertEquals("Offline", en.availabilityLabel(RiderAvailability.OFFLINE))
        assertEquals("غير متصل", ar.availabilityLabel(RiderAvailability.OFFLINE))
    }
}
