package com.example.data.local

import androidx.room.TypeConverter
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationStatus
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.VerificationFailureReason

class RiderTypeConverters {

    @TypeConverter
    fun fromDeliveryStage(stage: DeliveryStage): String = stage.name

    @TypeConverter
    fun toDeliveryStage(value: String): DeliveryStage =
        DeliveryStage.entries.find { it.name == value } ?: DeliveryStage.CANCELLED

    @TypeConverter
    fun fromDeliveryPaymentType(paymentType: DeliveryPaymentType): String = paymentType.name

    @TypeConverter
    fun toDeliveryPaymentType(value: String): DeliveryPaymentType =
        DeliveryPaymentType.entries.find { it.name == value } ?: DeliveryPaymentType.PREPAID

    @TypeConverter
    fun fromCodCollectionStatus(status: CodCollectionStatus): String = status.name

    @TypeConverter
    fun toCodCollectionStatus(value: String): CodCollectionStatus =
        CodCollectionStatus.entries.find { it.name == value } ?: CodCollectionStatus.UNKNOWN_UNREPORTED

    @TypeConverter
    fun fromVerificationMethod(method: DeliveryVerificationMethod): String = method.name

    @TypeConverter
    fun toVerificationMethod(value: String): DeliveryVerificationMethod =
        DeliveryVerificationMethod.entries.find { it.name == value } ?: DeliveryVerificationMethod.QR

    @TypeConverter
    fun fromVerificationStatus(status: DeliveryVerificationStatus): String = status.name

    @TypeConverter
    fun toVerificationStatus(value: String): DeliveryVerificationStatus =
        DeliveryVerificationStatus.entries.find { it.name == value } ?: DeliveryVerificationStatus.NOT_STARTED

    @TypeConverter
    fun fromVerificationFailureReason(reason: VerificationFailureReason?): String? = reason?.name

    @TypeConverter
    fun toVerificationFailureReason(value: String?): VerificationFailureReason? =
        value?.let { raw -> VerificationFailureReason.entries.find { it.name == raw } }

    @TypeConverter
    fun fromExceptionalDeliveryReason(reason: ExceptionalDeliveryReason?): String? = reason?.name

    @TypeConverter
    fun toExceptionalDeliveryReason(value: String?): ExceptionalDeliveryReason? =
        value?.let { raw -> ExceptionalDeliveryReason.entries.find { it.name == raw } }

    @TypeConverter
    fun fromExceptionalOutboxSyncStatus(status: ExceptionalOutboxSyncStatus): String = status.name

    @TypeConverter
    fun toExceptionalOutboxSyncStatus(value: String): ExceptionalOutboxSyncStatus =
        ExceptionalOutboxSyncStatus.entries.find { it.name == value }
            ?: ExceptionalOutboxSyncStatus.PENDING_SYNC
}
