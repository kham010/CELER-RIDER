package com.example.ui.onboarding

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.onboarding.RiderOnboardingServiceProvider
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderProfile
import com.example.domain.onboarding.MoroccanCities
import com.example.domain.onboarding.OnboardingError
import com.example.domain.onboarding.RiderDocumentType
import com.example.domain.onboarding.RiderOnboardingRepository
import com.example.domain.onboarding.VehicleType
import com.example.i18n.onboardingStringsFor
import com.example.ui.auth.AuthBannerMessage
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.components.ZelligeInnerBackdrop
import com.example.ui.theme.LocalAppLanguage
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileSetupScreen(
    profile: RiderProfile,
    onSignOut: () -> Unit,
    onSubmittedToReview: () -> Unit,
    onEmailNotConfirmed: () -> Unit,
    repository: RiderOnboardingRepository = RiderOnboardingServiceProvider.getRepository(),
    setupViewModel: ProfileSetupViewModel = viewModel(
        key = "profile_setup_${profile.id}_${profile.accountStatus.name}",
        factory = remember(profile.id, profile.accountStatus, repository) {
            ProfileSetupViewModel.factory(initialProfile = profile, repository = repository)
        }
    ),
    modifier: Modifier = Modifier
) {
    val state by setupViewModel.uiState.collectAsStateWithLifecycle()
    val navEvent by setupViewModel.navEvent.collectAsStateWithLifecycle()
    val language = LocalAppLanguage.current
    val strings = remember(language) { onboardingStringsFor(language) }
    val authStrings = LocalRiderStrings.current.auth
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var activeDocForCapture by remember { mutableStateOf<RiderDocumentType?>(null) }
    var activeTempCameraFile by remember { mutableStateOf<File?>(null) }
    var activeDocForGallery by remember { mutableStateOf<RiderDocumentType?>(null) }
    var cityMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(navEvent) {
        when (navEvent) {
            OnboardingNavEvent.SubmittedForReview -> {
                setupViewModel.consumeNavEvent()
                onSubmittedToReview()
            }
            OnboardingNavEvent.EmailNotConfirmed -> {
                setupViewModel.consumeNavEvent()
                onEmailNotConfirmed()
            }
            null -> Unit
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val docType = activeDocForCapture
        val tempFile = activeTempCameraFile
        activeDocForCapture = null
        activeTempCameraFile = null
        if (saved && docType != null && tempFile != null && tempFile.exists()) {
            coroutineScope.launch {
                val rawBytes = withContext(Dispatchers.IO) {
                    runCatching { tempFile.readBytes() }.getOrNull()
                }
                if (rawBytes != null) {
                    setupViewModel.processAndUploadDocument(docType, rawBytes) {
                        tempFile.delete()
                    }
                } else {
                    tempFile.delete()
                    setupViewModel.reportDocumentFailure(docType, OnboardingError.IMAGE_PROCESSING_FAILED)
                }
            }
        } else {
            tempFile?.delete()
        }
    }

    val pickMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val docType = activeDocForGallery
        activeDocForGallery = null
        if (uri != null && docType != null) {
            coroutineScope.launch {
                val rawBytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (rawBytes != null) {
                    setupViewModel.processAndUploadDocument(docType, rawBytes)
                } else {
                    setupViewModel.reportDocumentFailure(docType, OnboardingError.IMAGE_PROCESSING_FAILED)
                }
            }
        }
    }

    fun launchCameraFor(docType: RiderDocumentType) {
        val tempFile = createTempDocumentFile(context, docType)
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.onboarding.fileprovider",
                tempFile
            )
        }.getOrNull()
        if (uri == null) {
            tempFile.delete()
            setupViewModel.reportDocumentFailure(docType, OnboardingError.CAMERA_UNAVAILABLE)
            return
        }
        activeDocForCapture = docType
        activeTempCameraFile = tempFile
        try {
            takePictureLauncher.launch(uri)
        } catch (_: SecurityException) {
            tempFile.delete()
            activeDocForCapture = null
            activeTempCameraFile = null
            setupViewModel.reportDocumentFailure(docType, OnboardingError.CAMERA_UNAVAILABLE)
        } catch (_: ActivityNotFoundException) {
            tempFile.delete()
            activeDocForCapture = null
            activeTempCameraFile = null
            setupViewModel.reportDocumentFailure(docType, OnboardingError.CAMERA_UNAVAILABLE)
        }
    }

    fun launchGalleryFor(docType: RiderDocumentType) {
        activeDocForGallery = docType
        try {
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            activeDocForGallery = null
            setupViewModel.reportDocumentFailure(docType, OnboardingError.UNKNOWN)
        }
    }

    LaunchedEffect(state.approvedDocumentAction) {
        val action = state.approvedDocumentAction ?: return@LaunchedEffect
        setupViewModel.consumeApprovedDocumentAction()
        when (action.source) {
            DocumentPickSource.CAMERA -> launchCameraFor(action.documentType)
            DocumentPickSource.GALLERY -> launchGalleryFor(action.documentType)
        }
    }

    if (state.showPrivacyConsentDialog) {
        PrivacyConsentDialog(
            strings = strings,
            onAccept = setupViewModel::confirmPrivacyConsentDialog,
            onDismiss = setupViewModel::dismissPrivacyConsentDialog
        )
    }

    val screenTag = if (profile.accountStatus == RiderAccountStatus.REJECTED) {
        "auth_status_rejected_screen"
    } else {
        "auth_status_profile_incomplete_screen"
    }

    ZelligeInnerBackdrop(modifier = modifier.fillMaxSize().testTag(screenTag)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Top header row with always-visible Sign Out button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.isRejected) strings.rejectedScreenTitle else strings.screenTitle,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = strings.screenSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onSignOut,
                            enabled = !state.isSubmitting,
                            modifier = Modifier.testTag("auth_status_sign_out_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = authStrings.signOutAction,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = authStrings.signOutAction,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    // Prominent rejection banner at top for REJECTED riders
                    if (state.isRejected) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = StatusError.copy(alpha = 0.13f),
                            border = BorderStroke(1.5.dp, StatusError.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_rejection_reason_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Cancel,
                                        contentDescription = null,
                                        tint = StatusError,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = strings.rejectedBannerTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = StatusError
                                    )
                                }
                                if (!state.rejectionReason.isNullOrBlank()) {
                                    Text(
                                        text = state.rejectionReason.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = strings.rejectedBannerHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Profile Details Card
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = strings.profileSectionTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )

                            val showNameError = state.profileValidationTriggered && !state.isFullNameValid
                            OutlinedTextField(
                                value = state.fullName,
                                onValueChange = setupViewModel::onFullNameChange,
                                label = { Text(strings.fullNameLabel) },
                                placeholder = { Text(strings.fullNamePlaceholder) },
                                leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                                isError = showNameError,
                                supportingText = if (showNameError) {
                                    { Text(strings.fullNameError) }
                                } else null,
                                singleLine = true,
                                enabled = !state.isSubmitting,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_full_name_input")
                            )

                            val showPhoneError = state.profileValidationTriggered && !state.isPhoneValid
                            OutlinedTextField(
                                value = state.phone,
                                onValueChange = setupViewModel::onPhoneChange,
                                label = { Text(strings.phoneLabel) },
                                leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                                isError = showPhoneError,
                                supportingText = if (showPhoneError) {
                                    { Text(strings.phoneError) }
                                } else null,
                                singleLine = true,
                                enabled = !state.isSubmitting,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_phone_input")
                            )

                            val selectedCityDisplay = MoroccanCities.list
                                .firstOrNull { it.key == state.selectedCityKey }
                                ?.localizedName(language)
                                .orEmpty()
                            val showCityError = state.profileValidationTriggered && !state.isCityValid

                            ExposedDropdownMenuBox(
                                expanded = cityMenuExpanded,
                                onExpandedChange = { if (!state.isSubmitting) cityMenuExpanded = it },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = selectedCityDisplay,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(strings.cityLabel) },
                                    placeholder = { Text(strings.cityPlaceholder) },
                                    leadingIcon = { Icon(Icons.Filled.LocationCity, contentDescription = null) },
                                    trailingIcon = {
                                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = cityMenuExpanded)
                                    },
                                    isError = showCityError && state.selectedCityKey != MoroccanCities.OTHER_KEY,
                                    supportingText = if (showCityError && state.selectedCityKey != MoroccanCities.OTHER_KEY) {
                                        { Text(strings.cityError) }
                                    } else null,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                        .testTag("onboarding_city_dropdown")
                                )
                                ExposedDropdownMenu(
                                    expanded = cityMenuExpanded,
                                    onDismissRequest = { cityMenuExpanded = false }
                                ) {
                                    MoroccanCities.list.forEach { city ->
                                        DropdownMenuItem(
                                            text = { Text(city.localizedName(language)) },
                                            onClick = {
                                                setupViewModel.onCitySelected(city.key)
                                                cityMenuExpanded = false
                                            },
                                            modifier = Modifier.testTag("onboarding_city_option_${city.key}")
                                        )
                                    }
                                }
                            }

                            if (state.selectedCityKey == MoroccanCities.OTHER_KEY) {
                                OutlinedTextField(
                                    value = state.customCity,
                                    onValueChange = setupViewModel::onCustomCityChange,
                                    label = { Text(strings.customCityLabel) },
                                    placeholder = { Text(strings.customCityPlaceholder) },
                                    isError = showCityError,
                                    supportingText = if (showCityError) {
                                        { Text(strings.cityError) }
                                    } else null,
                                    singleLine = true,
                                    enabled = !state.isSubmitting,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("onboarding_custom_city_input")
                                )
                            }

                            Text(
                                text = strings.vehicleTypeLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                VehicleType.entries.forEach { vehicle ->
                                    val selected = state.vehicleType == vehicle
                                    FilterChip(
                                        selected = selected,
                                        onClick = { setupViewModel.onVehicleTypeSelected(vehicle) },
                                        enabled = !state.isSubmitting,
                                        label = { Text(strings.vehicleLabel(vehicle)) },
                                        shape = RoundedCornerShape(50),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ZelligeTerracottaStart,
                                            selectedLabelColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("onboarding_vehicle_${vehicle.name}")
                                    )
                                }
                            }
                            Text(
                                text = strings.vehicleChangeNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Documents Section Header & Progress
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.documentsSectionTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${strings.documentsProgressPrefix} ${state.uploadedRequiredCount}/${state.requiredDocuments.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = ZelligeArchGold,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("onboarding_docs_progress")
                        )
                    }

                    if (state.isLoadingDocs) {
                        LinearProgressIndicator(
                            color = ZelligeArchGold,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (!state.privacyConsentAccepted) {
                        PrivacyConsentCard(
                            accepted = state.privacyConsentAccepted,
                            strings = strings,
                            onCheckedChange = setupViewModel::setPrivacyConsentAccepted
                        )
                    }

                    // One card per required document for the currently selected vehicle type
                    state.requiredDocuments.forEach { docType ->
                        OnboardingDocumentCard(
                            docType = docType,
                            status = state.statusFor(docType),
                            canRetryInPlace = setupViewModel.canRetryInPlace(docType),
                            isHighlightedMissing = docType in state.missingDocumentsFromServer,
                            strings = strings,
                            onTakePhoto = {
                                setupViewModel.requestDocumentPick(docType, DocumentPickSource.CAMERA)
                            },
                            onPickGallery = {
                                setupViewModel.requestDocumentPick(docType, DocumentPickSource.GALLERY)
                            },
                            onRetryUpload = {
                                setupViewModel.retryDocumentUpload(docType)
                            }
                        )
                    }

                    // Submission Error Banner
                    val submitError = state.submitError
                    if (submitError != null) {
                        val message = if (submitError == OnboardingError.MISSING_DOCUMENTS &&
                            state.missingDocumentsFromServer.isNotEmpty()
                        ) {
                            val labels = state.missingDocumentsFromServer.joinToString(", ") {
                                strings.documentLabel(it)
                            }
                            "${strings.missingDocumentsPrefix} $labels"
                        } else {
                            strings.errorMessage(submitError)
                        }
                        AuthBannerMessage(
                            message = message,
                            isError = true,
                            modifier = Modifier.testTag("onboarding_submit_error_banner")
                        )
                    }

                    if (!state.isSubmitEnabled && !state.isSubmitting) {
                        Text(
                            text = strings.submitIncompleteHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    ZelligeGradientButton(
                        onClick = setupViewModel::submitForReview,
                        enabled = state.isSubmitEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_submit_review_btn")
                    ) {
                        if (state.isSubmitting) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = strings.submittingLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        } else {
                            Text(
                                text = strings.submitForReviewAction,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

private fun createTempDocumentFile(context: Context, docType: RiderDocumentType): File {
    val dir = File(context.cacheDir, "onboarding_docs").apply { mkdirs() }
    return File(dir, "${docType.remoteValue}_${System.currentTimeMillis()}.jpg")
}
