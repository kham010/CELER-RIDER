package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.DeliveryDining
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.os.Build
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.auth.RiderAuthServiceProvider
import com.example.data.config.SupportConfig
import com.example.data.location.LiveTrackingManager
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderSessionState
import com.example.domain.dispatch.DispatchUserNotice
import com.example.data.model.RiderAvailability
import com.example.i18n.DispatchStrings
import com.example.navigation.RiderRoutes
import com.example.ui.auth.AuthGate
import com.example.ui.components.AwidegTopBar
import com.example.ui.components.DemoModeTopBanner
import com.example.ui.components.LocalNetworkOnline
import com.example.ui.components.NotificationPermissionRationaleDialog
import com.example.ui.components.OfflineStatusBanner
import com.example.ui.components.ZelligeInnerBackdrop
import com.example.ui.components.hasPostNotificationsPermission
import com.example.ui.components.openExternalMaps
import com.example.ui.components.rememberNotificationPermissionController
import com.example.ui.cod.CodDepositScreen
import com.example.ui.cod.MyCodDepositsScreen
import com.example.ui.components.CodCashCardActions
import com.example.ui.screens.DeliveryVerificationScreen
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.ProfileSettingsUiState
import com.example.ui.screens.RiderDeliveriesScreen
import com.example.ui.screens.RiderEarningsScreen
import com.example.ui.screens.RiderHomeScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.AwidegTheme
import com.example.ui.theme.LocalDispatchStrings
import com.example.ui.theme.LocalLiveTrackingStrings
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.LocalSharedUiStrings
import com.example.ui.theme.MoroccanNavy
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.viewmodel.AwidegViewModel
import com.example.ui.viewmodel.CodDepositViewModel
import com.example.ui.viewmodel.CodSettlementViewModel
import com.example.ui.viewmodel.RiderViewModel
import com.example.util.PhoneActionHelper
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(MoroccanNavy.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(MoroccanNavy.toArgb())
        )
        setContent {
            val viewModel: AwidegViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            AwidegTheme(
                darkTheme = uiState.preferences.darkMode,
                language = uiState.preferences.language
            ) {
                AuthGate(onSelectLanguage = viewModel::setLanguage) { hasSession, onSignOut ->
                    RiderAppRoot(
                        viewModel = viewModel,
                        onSignOut = if (hasSession) onSignOut else null
                    )
                }
            }
        }
    }
}

@Composable
private fun RiderAppRoot(
    viewModel: AwidegViewModel,
    onSignOut: (() -> Unit)? = null
) {
    val appContext = LocalContext.current
    val riderViewModel: RiderViewModel = viewModel(
        factory = remember(appContext) { RiderViewModel.factory(appContext) }
    )
    val codSettlementViewModel: CodSettlementViewModel = viewModel(
        factory = remember { CodSettlementViewModel.factory() }
    )
    val codDepositViewModel: CodDepositViewModel = viewModel(
        factory = remember { CodDepositViewModel.factory() }
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val riderUiState by riderViewModel.uiState.collectAsStateWithLifecycle()
    val codSettlementState by codSettlementViewModel.uiState.collectAsStateWithLifecycle()
    val codDepositState by codDepositViewModel.uiState.collectAsStateWithLifecycle()
    val sharedStrings = LocalSharedUiStrings.current
    val riderStrings = LocalRiderStrings.current
    val liveTrackingStrings = LocalLiveTrackingStrings.current
    val dispatchStrings = LocalDispatchStrings.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val accountStatus = if (onSignOut != null) RiderAccountStatus.ACTIVE else null
    val sessionFlow = remember { RiderAuthServiceProvider.getRepository().currentSession() }
    val riderSessionState by sessionFlow.collectAsStateWithLifecycle(
        initialValue = RiderSessionState.Loading
    )
    val signedInRiderId = (riderSessionState as? RiderSessionState.Authenticated)?.userId
    var isAppInForeground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    val liveTrackingState by remember(appContext) {
        LiveTrackingManager.observeState(appContext)
    }.collectAsStateWithLifecycle()
    var showNotificationRationale by remember { mutableStateOf(false) }

    val notificationPermission = rememberNotificationPermissionController { granted ->
        LiveTrackingManager.getController(appContext).setNotificationHidden(!granted)
        if (!granted) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar(liveTrackingStrings.notificationHiddenHint)
            }
        }
    }

    LaunchedEffect(uiState.preferences.language) {
        LiveTrackingManager.currentLanguage = uiState.preferences.language
    }

    LaunchedEffect(
        signedInRiderId,
        riderUiState.availability,
        accountStatus,
        uiState.preferences.demoModeEnabled,
        isAppInForeground,
        uiState.isOnline
    ) {
        riderViewModel.updateDispatchSubscription(
            riderId = signedInRiderId,
            accountStatus = accountStatus,
            demoMode = uiState.preferences.demoModeEnabled,
            isAppInForeground = isAppInForeground,
            isNetworkOnline = uiState.isOnline
        )
    }

    LaunchedEffect(signedInRiderId, accountStatus, uiState.preferences.demoModeEnabled) {
        if (signedInRiderId != null &&
            accountStatus == RiderAccountStatus.ACTIVE &&
            !uiState.preferences.demoModeEnabled
        ) {
            riderViewModel.reconcileActiveDelivery(
                accountStatus = accountStatus,
                demoMode = false
            )
        }
    }

    LaunchedEffect(riderUiState.dispatchNotice) {
        val notice = riderUiState.dispatchNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(dispatchNoticeMessage(notice, dispatchStrings))
        riderViewModel.clearDispatchNotice()
    }

    LaunchedEffect(
        riderUiState.availability,
        riderUiState.activeDelivery != null,
        riderUiState.locationPermissionStatus.isAnyGranted,
        uiState.preferences.demoModeEnabled,
        uiState.isOnline,
        accountStatus
    ) {
        val hasPermission = LiveTrackingManager.hasForegroundLocationPermission(appContext)
        LiveTrackingManager.updateConditions(
            context = appContext,
            riderStatus = riderUiState.availability,
            accountStatus = accountStatus,
            hasPermission = hasPermission,
            demoMode = uiState.preferences.demoModeEnabled,
            hasActiveDelivery = riderUiState.activeDelivery != null,
            isNetworkOnline = uiState.isOnline,
            allowStartService = false
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val isOnlineTracking = riderUiState.availability != RiderAvailability.OFFLINE ||
                riderUiState.activeDelivery != null
            if (isOnlineTracking && !uiState.preferences.demoModeEnabled) {
                LiveTrackingManager.getController(appContext)
                    .setNotificationHidden(!hasPostNotificationsPermission(appContext))
            }
        }
    }

    val completedCount = riderUiState.deliveryHistory.size
    var lastCompletedCount by remember { mutableStateOf<Int?>(null) }
    val isActiveProdRider = signedInRiderId != null &&
        accountStatus == RiderAccountStatus.ACTIVE &&
        !uiState.preferences.demoModeEnabled

    LaunchedEffect(
        isActiveProdRider,
        uiState.preferences.demoModeEnabled,
        uiState.isOnline,
        codSettlementState.summary?.balanceCentimes
    ) {
        codSettlementViewModel.updateSession(
            activeRider = signedInRiderId != null && accountStatus == RiderAccountStatus.ACTIVE,
            demoMode = uiState.preferences.demoModeEnabled,
            networkOnline = uiState.isOnline
        )
        codDepositViewModel.updateSession(
            activeProdRider = isActiveProdRider,
            balanceCentimes = codSettlementState.summary?.balanceCentimes ?: 0L,
            networkOnline = uiState.isOnline
        )
    }

    LaunchedEffect(completedCount, isActiveProdRider) {
        val prev = lastCompletedCount
        lastCompletedCount = completedCount
        if (prev != null && completedCount > prev && isActiveProdRider) {
            codSettlementViewModel.refreshSummary(isPullToRefresh = false)
        }
    }

    DisposableEffect(appContext, riderViewModel, lifecycleOwner) {
        LiveTrackingManager.registerCallbacks(
            onGoOfflineFromNotification = {
                if (riderViewModel.uiState.value.activeDelivery == null) {
                    riderViewModel.goOffline()
                    true
                } else {
                    false
                }
            },
            onNotActiveDetected = { riderViewModel.goOffline() }
        )
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppInForeground = true
                    val hasPermission = LiveTrackingManager.hasForegroundLocationPermission(appContext)
                    LiveTrackingManager.updateConditions(
                        context = appContext,
                        riderStatus = riderViewModel.uiState.value.availability,
                        accountStatus = accountStatus,
                        hasPermission = hasPermission,
                        demoMode = uiState.preferences.demoModeEnabled,
                        hasActiveDelivery = riderViewModel.uiState.value.activeDelivery != null,
                        isNetworkOnline = uiState.isOnline,
                        allowStartService = false
                    )
                    riderViewModel.reconcileActiveDelivery(
                        accountStatus = accountStatus,
                        demoMode = uiState.preferences.demoModeEnabled
                    )
                    codSettlementViewModel.refreshSummary(isPullToRefresh = false)
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            LiveTrackingManager.registerCallbacks(null, null)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isWelcomeRoute = currentRoute == null || currentRoute == RiderRoutes.WELCOME
    val isVerificationRoute = currentRoute == RiderRoutes.DELIVERY_VERIFICATION ||
        currentRoute == RiderRoutes.COD_DEPOSIT ||
        currentRoute == RiderRoutes.COD_MY_DEPOSITS
    val showBottomBar = currentRoute in RiderRoutes.bottomBarRoutes

    val handleSignOut: (() -> Unit)? = onSignOut?.let { signOut ->
        {
            riderViewModel.stopDispatchRealtime()
            LiveTrackingManager.onSignOut(appContext)
            signOut()
        }
    }

    CompositionLocalProvider(LocalNetworkOnline provides uiState.isOnline) {
        ZelligeInnerBackdrop(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (!isWelcomeRoute && !isVerificationRoute) {
                        AwidegTopBar()
                    }
                },
                bottomBar = {
                    if (showBottomBar) {
                        Column {
                            HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                val items = listOf(
                                    Triple(
                                        RiderRoutes.HOME,
                                        sharedStrings.riderNavHome,
                                        Icons.Filled.Home to Icons.Outlined.Home
                                    ),
                                    Triple(
                                        RiderRoutes.DELIVERIES,
                                        sharedStrings.riderNavDeliveries,
                                        Icons.Filled.DeliveryDining to Icons.Outlined.DeliveryDining
                                    ),
                                    Triple(
                                        RiderRoutes.EARNINGS,
                                        sharedStrings.riderNavEarnings,
                                        Icons.Filled.AccountBalanceWallet to Icons.Outlined.AccountBalanceWallet
                                    ),
                                    Triple(
                                        RiderRoutes.PROFILE,
                                        sharedStrings.riderNavProfile,
                                        Icons.Filled.Person to Icons.Outlined.Person
                                    )
                                )
                                items.forEach { (route, label, icons) ->
                                    val selected = currentRoute == route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(route) {
                                                popUpTo(RiderRoutes.HOME) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) icons.first else icons.second,
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = Color.White,
                                            selectedTextColor = ZelligeArchGold,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            indicatorColor = ZelligeTerracottaStart
                                        ),
                                        modifier = Modifier.testTag("nav_$route")
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    AnimatedVisibility(visible = uiState.preferences.demoModeEnabled) {
                        DemoModeTopBanner(
                            modifier = if (isWelcomeRoute || isVerificationRoute) {
                                Modifier.statusBarsPadding()
                            } else {
                                Modifier
                            }
                        )
                    }
                    AnimatedVisibility(visible = !uiState.isOnline) {
                        OfflineStatusBanner(
                            onRetry = viewModel::retryNetworkConnectivity,
                            modifier = if ((isWelcomeRoute || isVerificationRoute) && !uiState.preferences.demoModeEnabled) {
                                Modifier.statusBarsPadding()
                            } else {
                                Modifier
                            }
                        )
                    }
                    NavHost(
                        navController = navController,
                        startDestination = RiderRoutes.WELCOME,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        composable(RiderRoutes.WELCOME) {
                            WelcomeScreen(
                                onGetStarted = {
                                    navController.navigate(RiderRoutes.HOME) {
                                        popUpTo(RiderRoutes.WELCOME) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                },
                                onSelectLanguage = viewModel::setLanguage
                            )
                        }

                        composable(RiderRoutes.HOME) {
                            RiderHomeScreen(
                                uiState = riderUiState,
                                riderName = uiState.preferences.fullName,
                                onNavigateToProfile = {
                                    navController.navigate(RiderRoutes.PROFILE) {
                                        popUpTo(RiderRoutes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onGoOnline = {
                                    riderViewModel.goOnline()
                                    val hasPermission = LiveTrackingManager.hasForegroundLocationPermission(appContext)
                                    if (
                                        !uiState.preferences.demoModeEnabled &&
                                        accountStatus == RiderAccountStatus.ACTIVE &&
                                        hasPermission
                                    ) {
                                        LiveTrackingManager.updateConditions(
                                            context = appContext,
                                            riderStatus = RiderAvailability.ONLINE_IDLE,
                                            accountStatus = accountStatus,
                                            hasPermission = true,
                                            demoMode = false,
                                            hasActiveDelivery = riderUiState.activeDelivery != null,
                                            isNetworkOnline = uiState.isOnline,
                                            allowStartService = true
                                        )
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            !notificationPermission.isGranted
                                        ) {
                                            showNotificationRationale = true
                                        }
                                    }
                                },
                                onGoOffline = {
                                    if (riderUiState.activeDelivery == null) {
                                        LiveTrackingManager.onGoingOffline(appContext)
                                    }
                                    riderViewModel.goOffline()
                                },
                                onAcceptOffer = riderViewModel::acceptOffer,
                                onDeclineOffer = riderViewModel::declineOffer,
                                onExpireOffer = riderViewModel::expireOffer,
                                onAdvanceDeliveryStage = riderViewModel::advanceToNextStage,
                                onDismissError = riderViewModel::clearActionError,
                                onVerifyDelivery = {
                                    riderViewModel.clearVerificationFeedback()
                                    navController.navigate(RiderRoutes.DELIVERY_VERIFICATION) {
                                        launchSingleTop = true
                                    }
                                },
                                onRetryPendingVerification = riderViewModel::retryPendingVerification,
                                onRetryExceptionalSync = riderViewModel::retryPendingExceptionalOutbox,
                                onRefreshLocation = riderViewModel::refreshLocation,
                                liveTrackingState = liveTrackingState,
                                currentTimeProvider = {
                                    System.currentTimeMillis() + riderUiState.serverClockOffsetMillis
                                },
                                showCodBlockedBanner = codSettlementState.showHomeBlockedBanner,
                                onDismissCodBlockedBanner = codSettlementViewModel::dismissBlockedBanner
                            )
                        }

                        composable(RiderRoutes.DELIVERIES) {
                            RiderDeliveriesScreen(
                                uiState = riderUiState,
                                onAdvanceDeliveryStage = riderViewModel::advanceToNextStage,
                                onNavigateToHome = {
                                    navController.navigate(RiderRoutes.HOME) {
                                        popUpTo(RiderRoutes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onDismissError = riderViewModel::clearActionError,
                                onVerifyDelivery = {
                                    riderViewModel.clearVerificationFeedback()
                                    navController.navigate(RiderRoutes.DELIVERY_VERIFICATION) {
                                        launchSingleTop = true
                                    }
                                },
                                onRetryPendingVerification = riderViewModel::retryPendingVerification,
                                onRetryExceptionalSync = riderViewModel::retryPendingExceptionalOutbox,
                                onOpenMaps = { point ->
                                    val opened = openExternalMaps(
                                        context = appContext,
                                        lat = point.latitude,
                                        lng = point.longitude,
                                        label = point.label,
                                        isOnline = riderUiState.isOnline
                                    )
                                    if (!opened) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(riderStrings.noMapsAppAvailable)
                                        }
                                    }
                                },
                                onCallContact = { phone ->
                                    val result = PhoneActionHelper.openPhoneDialer(appContext, phone)
                                    PhoneActionHelper.errorMessageFor(result.outcome, sharedStrings)?.let { errorMsg ->
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(errorMsg)
                                        }
                                    }
                                }
                            )
                        }

                        composable(RiderRoutes.DELIVERY_VERIFICATION) {
                            DeliveryVerificationScreen(
                                uiState = riderUiState,
                                onBack = {
                                    riderViewModel.clearVerificationFeedback()
                                    navController.popBackStack()
                                },
                                onSubmitQrPayload = riderViewModel::submitQrVerification,
                                onSubmitOtp = riderViewModel::submitOtpVerification,
                                onRetryPendingVerification = riderViewModel::retryPendingVerification,
                                onReportExceptionalDelivery = riderViewModel::reportExceptionalDelivery,
                                onClearFeedback = riderViewModel::clearVerificationFeedback,
                                onRetryExceptionalOutbox = riderViewModel::retryPendingExceptionalOutbox,
                                onCancelOfflinePendingVerification = riderViewModel::cancelOfflinePendingVerification,
                                onReportCodCashCollected = riderViewModel::reportCodCashCollected
                            )
                        }

                        composable(RiderRoutes.EARNINGS) {
                            LaunchedEffect(isActiveProdRider) {
                                if (isActiveProdRider) {
                                    codSettlementViewModel.refreshSummary(isPullToRefresh = false)
                                    codDepositViewModel.refreshClaims(isPullToRefresh = false)
                                }
                            }
                            RiderEarningsScreen(
                                uiState = riderUiState,
                                onRefreshEarnings = {
                                    riderViewModel.refreshEarnings()
                                    codSettlementViewModel.refreshSummary(isPullToRefresh = false)
                                    codDepositViewModel.refreshClaims(isPullToRefresh = false)
                                },
                                onDismissError = riderViewModel::clearActionError,
                                codSettlementState = codSettlementState,
                                codActions = remember(codSettlementViewModel, codDepositViewModel, isActiveProdRider) {
                                    CodCashCardActions(
                                        onRefresh = {
                                            codSettlementViewModel.refreshSummary(isPullToRefresh = true)
                                            codDepositViewModel.refreshClaims(isPullToRefresh = false)
                                        },
                                        onOpenHistory = codSettlementViewModel::openHistory,
                                        onCloseHistory = codSettlementViewModel::closeHistory,
                                        onRetryHistory = codSettlementViewModel::refreshLedger,
                                        onLoadMoreHistory = codSettlementViewModel::loadMoreLedger,
                                        onOpenDeposit = if (isActiveProdRider) {
                                            {
                                                codDepositViewModel.prepareDepositScreen(
                                                    balanceCentimes = codSettlementState.summary?.balanceCentimes ?: 0L,
                                                    networkOnline = uiState.isOnline
                                                )
                                                navController.navigate(RiderRoutes.COD_DEPOSIT) { launchSingleTop = true }
                                            }
                                        } else {
                                            null
                                        },
                                        onOpenMyDeposits = if (isActiveProdRider) {
                                            {
                                                codDepositViewModel.refreshClaims(isPullToRefresh = false)
                                                navController.navigate(RiderRoutes.COD_MY_DEPOSITS) { launchSingleTop = true }
                                            }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            )
                        }

                        composable(RiderRoutes.COD_DEPOSIT) {
                            CodDepositScreen(
                                state = codDepositState,
                                onBack = { navController.popBackStack() },
                                onAmountChanged = codDepositViewModel::updateAmountInput,
                                onMethodSelected = codDepositViewModel::selectMethod,
                                onReferenceChanged = codDepositViewModel::updateReferenceInput,
                                onReceiptBytesPicked = { rawBytes, onDone ->
                                    codDepositViewModel.processReceiptBytes(rawBytes, onDone)
                                },
                                onLocalError = codDepositViewModel::reportLocalError,
                                onSubmit = {
                                    codDepositViewModel.submitDeposit(
                                        riderId = signedInRiderId,
                                        onClaimSubmitted = {
                                            codSettlementViewModel.refreshSummary(isPullToRefresh = false)
                                        }
                                    )
                                },
                                onDoneAfterSuccess = {
                                    codDepositViewModel.resetForNewDeposit()
                                    navController.popBackStack()
                                }
                            )
                        }

                        composable(RiderRoutes.COD_MY_DEPOSITS) {
                            MyCodDepositsScreen(
                                state = codDepositState,
                                onBack = { navController.popBackStack() },
                                onRefresh = { codDepositViewModel.refreshClaims(isPullToRefresh = true) },
                                onSendNewDeposit = {
                                    codDepositViewModel.resetForNewDeposit()
                                    codDepositViewModel.prepareDepositScreen(
                                        balanceCentimes = codSettlementState.summary?.balanceCentimes ?: 0L,
                                        networkOnline = uiState.isOnline
                                    )
                                    navController.navigate(RiderRoutes.COD_DEPOSIT) { launchSingleTop = true }
                                }
                            )
                        }

                        composable(RiderRoutes.PROFILE) {
                            ProfileSettingsScreen(
                                state = ProfileSettingsUiState(
                                    fullName = uiState.preferences.fullName,
                                    email = uiState.preferences.email,
                                    phone = uiState.preferences.phone,
                                    language = uiState.preferences.language,
                                    darkMode = uiState.preferences.darkMode,
                                    orderNotificationsEnabled = uiState.preferences.orderNotificationsEnabled,
                                    demoModeEnabled = BuildConfig.DEBUG && uiState.preferences.demoModeEnabled,
                                    notifications = uiState.notifications,
                                    unreadNotificationCount = uiState.unreadNotificationCount
                                ),
                                onUpdateProfile = { fullName, email, phone ->
                                    val saved = viewModel.updateProfile(fullName, email, phone)
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(
                                            if (saved) sharedStrings.profileSaved else sharedStrings.phoneInvalidError
                                        )
                                    }
                                },
                                onToggleOrderNotifications = viewModel::setOrderNotificationsEnabled,
                                onMarkNotificationRead = viewModel::markNotificationRead,
                                onMarkAllNotificationsRead = viewModel::markAllNotificationsRead,
                                onDeleteNotification = viewModel::deleteNotification,
                                onClearNotifications = viewModel::clearNotifications,
                                onSelectLanguage = viewModel::setLanguage,
                                onToggleDarkMode = viewModel::setDarkMode,
                                supportPhone = SupportConfig.validatedSupportPhone(),
                                onToggleDemoMode = if (BuildConfig.DEBUG) viewModel::setDemoModeEnabled else null,
                                onSignOut = handleSignOut
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNotificationRationale) {
        NotificationPermissionRationaleDialog(
            onAllowClick = {
                showNotificationRationale = false
                notificationPermission.requestPermission()
            },
            onLaterClick = {
                showNotificationRationale = false
                LiveTrackingManager.getController(appContext).setNotificationHidden(true)
            }
        )
    }
}

private fun dispatchNoticeMessage(
    notice: DispatchUserNotice,
    strings: DispatchStrings
): String = when (notice) {
    DispatchUserNotice.OFFER_EXPIRED -> strings.offerExpired
    DispatchUserNotice.OFFER_NOT_PENDING -> strings.offerNotPending
    DispatchUserNotice.ORDER_UNAVAILABLE -> strings.orderUnavailable
    DispatchUserNotice.OFFER_NOT_FOUND -> strings.offerNotFound
    DispatchUserNotice.RIDER_NOT_ACTIVE -> strings.riderNotActive
    DispatchUserNotice.UNAUTHENTICATED -> strings.unauthenticated
    DispatchUserNotice.ALREADY_HAS_ACTIVE_DELIVERY -> strings.alreadyHasActiveDelivery
    DispatchUserNotice.DELIVERY_NOT_FOUND -> strings.deliveryNotFound
    DispatchUserNotice.INVALID_TRANSITION -> strings.invalidTransition
    DispatchUserNotice.STAGE_UPDATE_RETRY -> strings.stageUpdateRetry
    DispatchUserNotice.DELIVERY_NO_LONGER_ACTIVE -> strings.deliveryNoLongerActive
    DispatchUserNotice.NETWORK_ERROR -> strings.networkError
    DispatchUserNotice.GENERIC_ERROR -> strings.genericError
}
