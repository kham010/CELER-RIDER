package com.example.ui.cod

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositError
import com.example.domain.cod.CodDepositInstructions
import com.example.i18n.CodDepositStrings
import com.example.ui.components.formatCentimesMad
import com.example.ui.theme.LocalCodDepositStrings
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.viewmodel.CodDepositUiState
import com.example.ui.viewmodel.DepositLocalError
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CodDepositScreen(
    state: CodDepositUiState,
    onBack: () -> Unit,
    onAmountChanged: (String) -> Unit,
    onMethodSelected: (CodDepositClaimMethod) -> Unit,
    onReferenceChanged: (String) -> Unit,
    onReceiptBytesPicked: (ByteArray, () -> Unit) -> Unit,
    onLocalError: (DepositLocalError) -> Unit,
    onSubmit: () -> Unit,
    onDoneAfterSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var tempCameraFile by remember { mutableStateOf<File?>(null) }

    BackHandler(onBack = onBack)

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = tempCameraFile
        tempCameraFile = null
        if (success && file != null && file.exists()) {
            coroutineScope.launch {
                val rawBytes = withContext(Dispatchers.IO) {
                    runCatching { file.readBytes() }.getOrNull()
                }
                file.delete()
                if (rawBytes != null) {
                    onReceiptBytesPicked(rawBytes) { file.delete() }
                } else {
                    onLocalError(DepositLocalError.INVALID_IMAGE)
                }
            }
        } else {
            file?.delete()
        }
    }

    val pickMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val rawBytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (rawBytes != null) {
                    onReceiptBytesPicked(rawBytes) {}
                } else {
                    onLocalError(DepositLocalError.INVALID_IMAGE)
                }
            }
        }
    }

    fun launchCamera() {
        val file = createTempReceiptFile(context)
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.onboarding.fileprovider",
                file
            )
        }.getOrNull()
        if (uri == null) {
            file.delete()
            onLocalError(DepositLocalError.CAMERA_UNAVAILABLE)
            return
        }
        tempCameraFile = file
        try {
            takePictureLauncher.launch(uri)
        } catch (_: SecurityException) {
            file.delete()
            tempCameraFile = null
            onLocalError(DepositLocalError.CAMERA_UNAVAILABLE)
        } catch (_: ActivityNotFoundException) {
            file.delete()
            tempCameraFile = null
            onLocalError(DepositLocalError.CAMERA_UNAVAILABLE)
        }
    }

    fun launchGallery() {
        try {
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            onLocalError(DepositLocalError.INVALID_IMAGE)
        }
    }

    CodDepositContent(
        state = state,
        onBack = onBack,
        onAmountChanged = onAmountChanged,
        onMethodSelected = onMethodSelected,
        onReferenceChanged = onReferenceChanged,
        onTakePhoto = ::launchCamera,
        onChooseGallery = ::launchGallery,
        onSubmit = onSubmit,
        onDoneAfterSuccess = onDoneAfterSuccess,
        modifier = modifier
    )
}

@Composable
fun CodDepositContent(
    state: CodDepositUiState,
    onBack: () -> Unit,
    onAmountChanged: (String) -> Unit,
    onMethodSelected: (CodDepositClaimMethod) -> Unit,
    onReferenceChanged: (String) -> Unit,
    onTakePhoto: () -> Unit,
    onChooseGallery: () -> Unit,
    onSubmit: () -> Unit,
    onDoneAfterSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalCodDepositStrings.current
    val clipboard = LocalClipboardManager.current
    var copiedKey by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag("cod_deposit_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("cod_deposit_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = strings.backLabel,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = strings.depositScreenTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (state.submitSuccess) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag("cod_deposit_success")
            ) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, StatusSuccess.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(StatusSuccess.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = StatusSuccess,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Text(
                            text = strings.submitSuccessTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = strings.submitSuccessSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = onDoneAfterSuccess,
                            colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("cod_deposit_done_btn")
                        ) {
                            Text(
                                text = strings.doneButton,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                InstructionsCard(
                    instructions = state.instructions,
                    isLoading = state.isInstructionsLoading,
                    copiedKey = copiedKey,
                    strings = strings,
                    onCopy = { key, value ->
                        clipboard.setText(AnnotatedString(value))
                        copiedKey = key
                    },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }

            if (!state.isNetworkOnline) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = StatusWarning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .testTag("cod_deposit_offline_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudOff,
                                contentDescription = null,
                                tint = StatusWarning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.offlineSubmitDisabled,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.24f)),
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    ) {
                        if (state.maxAllowedCentimes <= 0L) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = StatusInfo.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = strings.noRemainingBalanceMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.amountInput,
                            onValueChange = onAmountChanged,
                            label = { Text(strings.amountLabel) },
                            supportingText = {
                                Text(
                                    String.format(
                                        Locale.US,
                                        strings.amountMaxHintFormat,
                                        formatCentimesMad(state.maxAllowedCentimes)
                                    )
                                )
                            },
                            singleLine = true,
                            enabled = !state.isSubmitting,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cod_deposit_amount_input")
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = strings.methodLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilterChip(
                                    selected = state.selectedMethod == CodDepositClaimMethod.BANK_TRANSFER,
                                    onClick = { onMethodSelected(CodDepositClaimMethod.BANK_TRANSFER) },
                                    enabled = !state.isSubmitting,
                                    label = { Text(strings.methodBankTransfer) },
                                    leadingIcon = {
                                        Icon(Icons.Filled.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ZelligeTerracottaStart.copy(alpha = 0.2f),
                                        selectedLabelColor = ZelligeArchGold,
                                        selectedLeadingIconColor = ZelligeArchGold
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("cod_deposit_method_bank")
                                )
                                FilterChip(
                                    selected = state.selectedMethod == CodDepositClaimMethod.AGENT_COLLECTION,
                                    onClick = { onMethodSelected(CodDepositClaimMethod.AGENT_COLLECTION) },
                                    enabled = !state.isSubmitting,
                                    label = { Text(strings.methodAgentCollection) },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ZelligeTerracottaStart.copy(alpha = 0.2f),
                                        selectedLabelColor = ZelligeArchGold,
                                        selectedLeadingIconColor = ZelligeArchGold
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("cod_deposit_method_agent")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.referenceInput,
                            onValueChange = onReferenceChanged,
                            label = { Text(strings.referenceLabel) },
                            placeholder = { Text(strings.referencePlaceholder) },
                            singleLine = true,
                            enabled = !state.isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cod_deposit_reference_input")
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = strings.receiptLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            val previewBitmap = remember(state.receiptBytes) {
                                state.receiptBytes?.let { bytes ->
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                }
                            }

                            if (state.isProcessingImage) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = ZelligeTerracottaStart,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = strings.processingImageLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap,
                                    contentDescription = strings.receiptLabel,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .testTag("cod_deposit_receipt_preview")
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = onTakePhoto,
                                    enabled = !state.isSubmitting && !state.isProcessingImage,
                                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ZelligeArchGold),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("cod_deposit_take_photo_btn")
                                ) {
                                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (state.receiptBytes != null) strings.replacePhotoButton else strings.takePhotoButton,
                                        maxLines = 1
                                    )
                                }
                                OutlinedButton(
                                    onClick = onChooseGallery,
                                    enabled = !state.isSubmitting && !state.isProcessingImage,
                                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ZelligeArchGold),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("cod_deposit_gallery_btn")
                                ) {
                                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.chooseGalleryButton, maxLines = 1)
                                }
                            }
                        }

                        val errorMessage = resolveDepositErrorMessage(state.localError, state.serverError, strings)
                        if (errorMessage != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cod_deposit_error_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = onSubmit,
                            enabled = state.isNetworkOnline && !state.isSubmitting && !state.isProcessingImage && state.maxAllowedCentimes > 0L,
                            colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("cod_deposit_submit_btn")
                        ) {
                            if (state.isSubmitting) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.submittingLabel, color = Color.White, fontWeight = FontWeight.Bold)
                            } else {
                                Text(
                                    text = if (state.canRetrySubmitSamePath) strings.retrySubmitButton else strings.submitButton,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstructionsCard(
    instructions: CodDepositInstructions?,
    isLoading: Boolean,
    copiedKey: String?,
    strings: CodDepositStrings,
    onCopy: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.28f)),
        modifier = modifier.testTag("cod_deposit_instructions_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(18.dp))
                Text(
                    text = strings.instructionsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (isLoading && instructions == null) {
                CircularProgressIndicator(
                    color = ZelligeTerracottaStart,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
            } else if (instructions == null) {
                Text(
                    text = strings.instructionsUnavailable,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("cod_deposit_instructions_unavailable")
                )
            } else {
                instructions.fields.forEach { field ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(start = 12.dp, end = if (field.copyable) 2.dp else 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = instructionFieldLabel(field.key, strings),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = field.value,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (field.copyable) {
                            IconButton(
                                onClick = { onCopy(field.key, field.value) },
                                modifier = Modifier.testTag("cod_copy_${field.key}")
                            ) {
                                Icon(
                                    imageVector = if (copiedKey == field.key) Icons.Filled.CheckCircle else Icons.Filled.ContentCopy,
                                    contentDescription = if (copiedKey == field.key) strings.copiedMessage else strings.copyAction,
                                    tint = if (copiedKey == field.key) StatusSuccess else ZelligeArchGold,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                if (!instructions.instructionsText.isNullOrBlank()) {
                    Text(
                        text = instructions.instructionsText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun instructionFieldLabel(key: String, strings: CodDepositStrings): String = when (key.lowercase()) {
    "bankname" -> strings.labelBankName
    "accountholder" -> strings.labelAccountHolder
    "accountnumber" -> strings.labelAccountNumber
    "rib" -> strings.labelRib
    "iban" -> strings.labelIban
    "agency" -> strings.labelAgency
    "reference" -> strings.labelReference
    "phone" -> strings.labelPhone
    else -> key
}

private fun resolveDepositErrorMessage(
    localError: DepositLocalError?,
    serverError: CodDepositError?,
    strings: CodDepositStrings
): String? = when {
    localError != null -> when (localError) {
        DepositLocalError.INVALID_AMOUNT -> strings.errorInvalidAmount
        DepositLocalError.EXCEEDS_BALANCE -> strings.errorExceedsBalance
        DepositLocalError.INVALID_REFERENCE -> strings.errorInvalidReference
        DepositLocalError.MISSING_RECEIPT -> strings.errorMissingReceipt
        DepositLocalError.INVALID_IMAGE -> strings.errorInvalidImage
        DepositLocalError.FILE_TOO_LARGE -> strings.errorFileTooLarge
        DepositLocalError.CAMERA_UNAVAILABLE -> strings.errorCameraUnavailable
        DepositLocalError.OFFLINE -> strings.offlineSubmitDisabled
    }
    serverError != null -> when (serverError) {
        CodDepositError.UNAUTHENTICATED -> strings.errorUnauthenticated
        CodDepositError.RIDER_NOT_ALLOWED -> strings.errorRiderNotAllowed
        CodDepositError.INVALID_METHOD -> strings.errorInvalidMethod
        CodDepositError.INVALID_AMOUNT -> strings.errorInvalidAmount
        CodDepositError.INVALID_REFERENCE -> strings.errorInvalidReference
        CodDepositError.INVALID_RECEIPT -> strings.errorInvalidReceipt
        CodDepositError.RECEIPT_NOT_UPLOADED -> strings.errorReceiptNotUploaded
        CodDepositError.TOO_MANY_PENDING -> strings.errorTooManyPending
        CodDepositError.EXCEEDS_BALANCE -> strings.errorExceedsBalance
        CodDepositError.DUPLICATE_REFERENCE -> strings.errorDuplicateReference
        CodDepositError.NETWORK -> strings.errorNetwork
        CodDepositError.UNKNOWN -> strings.errorUnknown
    }
    else -> null
}

private fun createTempReceiptFile(context: Context): File {
    val dir = File(context.cacheDir, "onboarding_docs").apply { mkdirs() }
    return File(dir, "cod_receipt_${System.nanoTime()}.jpg")
}
