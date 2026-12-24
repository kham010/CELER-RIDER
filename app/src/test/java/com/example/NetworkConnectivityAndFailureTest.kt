package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RiderDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.AppNotification
import com.example.data.model.NotificationType
import com.example.data.network.AndroidConnectivityObserver
import com.example.data.network.ConnectivityObserver
import com.example.data.network.NetworkErrorReason
import com.example.data.network.NetworkFetchResult
import com.example.data.network.RemoteImageLoader
import com.example.data.network.SafeHttpBitmapFetcher
import com.example.data.repository.AwidegRepository
import com.example.i18n.AppLanguage
import com.example.ui.components.AwidegInteractiveMap
import com.example.ui.components.LocalNetworkOnline
import com.example.ui.components.MapPin
import com.example.ui.components.MapTileStore
import com.example.ui.components.OfflineStatusBanner
import com.example.ui.components.SafeRemoteImage
import com.example.ui.components.TileLoadOutcome
import com.example.ui.components.openExternalMaps
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.AwidegViewModel
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NetworkConnectivityAndFailureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeConnectivityObserver(
        initialOnline: Boolean,
        private val onRefresh: (() -> Boolean)? = null
    ) : ConnectivityObserver {
        private val _isOnline = MutableStateFlow(initialOnline)
        override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
        var released = false
            private set

        fun setOnline(online: Boolean) {
            _isOnline.value = online
        }

        override fun refresh(): Boolean {
            val next = onRefresh?.invoke() ?: _isOnline.value
            _isOnline.value = next
            return next
        }

        override fun release() {
            released = true
        }
    }

    private fun testTileBitmap(): ImageBitmap {
        return Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private val viewModelStores = mutableListOf<ViewModelStore>()

    private fun createTrackedViewModel(
        app: Application,
        observer: ConnectivityObserver
    ): Pair<ViewModelStore, AwidegViewModel> {
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AwidegViewModel(app, observer) as T
                }
            }
        )[AwidegViewModel::class.java]
        viewModelStores.add(store)
        return store to vm
    }

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            MapTileStore.resetForTesting()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            viewModelStores.forEach { it.clear() }
            viewModelStores.clear()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(80)
            shadowOf(Looper.getMainLooper()).idle()
            val app = ApplicationProvider.getApplicationContext<Application>()
            MapTileStore.resetForTesting()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    private fun waitUntil(
        timeoutMs: Long = 5000L,
        waitForCompose: Boolean = true,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            if (waitForCompose) composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        if (waitForCompose) composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `internet available reports online, hides offline banner, and caches map tiles`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val network: Network = cm.activeNetwork ?: ShadowNetwork.newInstance(42)
        val caps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowCm.setNetworkCapabilities(network, caps)

        val observer = AndroidConnectivityObserver(app)
        try {
            val active = cm.activeNetwork
            val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
            assertTrue(
                "Expected observer online; activeNetwork=$active, activeCaps=$activeCaps",
                observer.isOnline.value
            )
            val (_, vm) = createTrackedViewModel(app, observer)

            val calls = AtomicInteger(0)
            val bitmap = testTileBitmap()
            MapTileStore.resetForTesting(customDownloader = { _, online ->
                assertTrue(online)
                calls.incrementAndGet()
                NetworkFetchResult.Success(bitmap)
            })

            composeRule.setContent {
                val state by vm.uiState.collectAsState()
                AwidegTheme(darkTheme = false, language = AppLanguage.EN) {
                    CompositionLocalProvider(LocalNetworkOnline provides state.isOnline) {
                        Column {
                            AnimatedVisibility(visible = !state.isOnline) {
                                OfflineStatusBanner(onRetry = vm::retryNetworkConnectivity)
                            }
                            AwidegInteractiveMap(
                                centerLat = 33.5731,
                                centerLng = -7.5898,
                                initialZoom = 14f,
                                allowExpand = false,
                                showNavigateButton = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                            )
                        }
                    }
                }
            }

            waitUntil { vm.uiState.value.isOnline }
            composeRule.onNodeWithTag("offline_banner").assertDoesNotExist()
            composeRule.onNodeWithTag("map_offline_badge").assertDoesNotExist()

            val outcome = MapTileStore.ensureTile(14, 7846, 6579, darkStyle = false, isOnline = true)
            assertTrue(outcome == TileLoadOutcome.DOWNLOADED || outcome == TileLoadOutcome.CACHED)
            val callsAfterFirstEnsure = calls.get()
            assertTrue(callsAfterFirstEnsure >= 1)
            assertNotNull(MapTileStore.get(MapTileStore.tileKey(14, 7846, 6579, darkStyle = false)))

            // Second lookup hits cache with zero extra network calls
            val cachedOutcome = MapTileStore.ensureTile(14, 7846, 6579, darkStyle = false, isOnline = true)
            assertEquals(TileLoadOutcome.CACHED, cachedOutcome)
            assertEquals(callsAfterFirstEnsure, calls.get())
        } finally {
            observer.release()
        }
    }

    @Test
    fun `internet disconnected updates AndroidConnectivityObserver, shows localized offline UI, and skips network requests`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)

        val observer = AndroidConnectivityObserver(app)
        try {
            // Simulate active network loss via registered ConnectivityManager callback
            val activeNet = cm.activeNetwork
            shadowCm.clearAllNetworks()
            shadowCm.networkCallbacks.forEach { callback ->
                if (activeNet != null) callback.onLost(activeNet)
                callback.onUnavailable()
            }
            assertFalse(observer.refresh())
            assertFalse(observer.isOnline.value)

            val calls = AtomicInteger(0)
            MapTileStore.resetForTesting(customDownloader = { _, _ ->
                calls.incrementAndGet()
                NetworkFetchResult.Success(testTileBitmap())
            })

            val (_, vm) = createTrackedViewModel(app, observer)
            composeRule.setContent {
                val state by vm.uiState.collectAsState()
                AwidegTheme(darkTheme = false, language = AppLanguage.AR) {
                    CompositionLocalProvider(LocalNetworkOnline provides state.isOnline) {
                        Column {
                            AnimatedVisibility(visible = !state.isOnline) {
                                OfflineStatusBanner(onRetry = vm::retryNetworkConnectivity)
                            }
                            AwidegInteractiveMap(
                                centerLat = 33.5731,
                                centerLng = -7.5898,
                                initialZoom = 14f,
                                allowExpand = false,
                                showNavigateButton = false,
                                pins = listOf(MapPin("r1", 33.5731, -7.5898, "Dar Zellige")),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                            )
                        }
                    }
                }
            }

            waitUntil { !vm.uiState.value.isOnline }
            composeRule.onNodeWithTag("offline_banner").assertIsDisplayed()
            composeRule.onNodeWithText("وضع عدم الاتصال — البيانات المحلية متاحة").assertIsDisplayed()
            composeRule.onNodeWithTag("offline_retry_btn").assertIsDisplayed()
            composeRule.onNodeWithTag("map_offline_badge").assertIsDisplayed()

            val tileOutcome = MapTileStore.ensureTile(14, 7846, 6579, darkStyle = false, isOnline = false)
            assertEquals(TileLoadOutcome.SKIPPED_OFFLINE, tileOutcome)
            assertEquals(0, calls.get())
            assertFalse(MapTileStore.hasFailure(MapTileStore.tileKey(14, 7846, 6579, darkStyle = false)))
        } finally {
            observer.release()
        }
    }

    @Test
    fun `connectivity restored hides banner, advances tile retry epoch, and fetches previously skipped tiles`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var nowMs = 1_000L
        val calls = AtomicInteger(0)
        val bitmap = testTileBitmap()
        MapTileStore.resetForTesting(
            customDownloader = { _, online ->
                calls.incrementAndGet()
                if (online) NetworkFetchResult.Success(bitmap)
                else NetworkFetchResult.Failure(NetworkErrorReason.OFFLINE, retryable = true)
            },
            customClock = { nowMs }
        )

        var refreshResult = false
        val fakeObserver = FakeConnectivityObserver(
            initialOnline = false,
            onRefresh = { refreshResult }
        )
        val (_, vm) = createTrackedViewModel(app, fakeObserver)

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            AwidegTheme(darkTheme = false, language = AppLanguage.FR) {
                CompositionLocalProvider(LocalNetworkOnline provides state.isOnline) {
                    AnimatedVisibility(visible = !state.isOnline) {
                        OfflineStatusBanner(onRetry = vm::retryNetworkConnectivity)
                    }
                }
            }
        }

        waitUntil { !vm.uiState.value.isOnline }
        composeRule.onNodeWithTag("offline_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Mode hors ligne — données locales disponibles").assertIsDisplayed()

        // While offline, tile request is short-circuited without calling downloader
        assertEquals(
            TileLoadOutcome.SKIPPED_OFFLINE,
            MapTileStore.ensureTile(13, 3923, 3289, darkStyle = false, isOnline = false)
        )
        assertEquals(0, calls.get())

        val initialEpoch = MapTileStore.retryEpoch.value

        // Connectivity returns -> ViewModel hides offline banner and signals MapTileStore.onConnectivityRestored()
        refreshResult = true
        fakeObserver.setOnline(true)
        waitUntil { vm.uiState.value.isOnline && MapTileStore.retryEpoch.value > initialEpoch }
        composeRule.onNodeWithTag("offline_banner").assertDoesNotExist()

        // Previously skipped tile downloads on first attempt after connectivity returns
        val restoredOutcome = MapTileStore.ensureTile(13, 3923, 3289, darkStyle = false, isOnline = true)
        assertEquals(TileLoadOutcome.DOWNLOADED, restoredOutcome)
        assertEquals(1, calls.get())

        // Manual retry action also works cleanly when online
        val epochBeforeManualRetry = MapTileStore.retryEpoch.value
        vm.retryNetworkConnectivity()
        assertEquals(epochBeforeManualRetry + 1, MapTileStore.retryEpoch.value)
    }

    @Test
    fun `network request failures and invalid responses are handled without crashing and SafeRemoteImage keeps local fallback`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Unsupported URL scheme does not throw
        val badUrl = SafeHttpBitmapFetcher.fetchBitmap("ftp://example.com/image.png", isOnline = true)
        assertTrue(badUrl is NetworkFetchResult.Failure)
        assertEquals(NetworkErrorReason.IO_ERROR, (badUrl as NetworkFetchResult.Failure).reason)
        assertFalse(badUrl.retryable)

        // 2. Offline fetch fails gracefully without touching sockets
        val offlineRes = SafeHttpBitmapFetcher.fetchBitmap("https://tile.openstreetmap.org/14/1/1.png", isOnline = false)
        assertTrue(offlineRes is NetworkFetchResult.Failure)
        assertEquals(NetworkErrorReason.OFFLINE, (offlineRes as NetworkFetchResult.Failure).reason)

        // 3. HTTP 404 is treated as permanent failure; tile map records failure cleanly without throwing
        val downloaderCalls = AtomicInteger(0)
        MapTileStore.resetForTesting(customDownloader = { _, _ ->
            downloaderCalls.incrementAndGet()
            NetworkFetchResult.Failure(NetworkErrorReason.HTTP_ERROR, httpCode = 404, retryable = false)
        })
        val notFoundOutcome = MapTileStore.ensureTile(14, 100, 100, darkStyle = false, isOnline = true)
        assertEquals(TileLoadOutcome.FAILED, notFoundOutcome)
        val key404 = MapTileStore.tileKey(14, 100, 100, darkStyle = false)
        assertTrue(MapTileStore.hasFailure(key404))
        assertNull(MapTileStore.get(key404))
        // Repeated call for permanent 404 does not re-hit downloader until manual retry
        assertEquals(TileLoadOutcome.FAILED, MapTileStore.ensureTile(14, 100, 100, darkStyle = false, isOnline = true))
        val callsAfter404 = downloaderCalls.get()
        assertEquals(2, callsAfter404) // primary + osm fallback once

        // 4. RemoteImageLoader failure + SafeRemoteImage renders fallback drawable without crash
        val imageCalls = AtomicInteger(0)
        val imageLoader = RemoteImageLoader(
            fetcher = { _, _ ->
                imageCalls.incrementAndGet()
                NetworkFetchResult.Failure(NetworkErrorReason.TIMEOUT, retryable = true, message = "Read timed out")
            }
        )
        val loadFailure = imageLoader.load("https://awideg.app/broken.jpg", isOnline = true)
        assertTrue(loadFailure is NetworkFetchResult.Failure)
        assertEquals(1, imageCalls.get())

        composeRule.setContent {
            AwidegTheme(darkTheme = false, language = AppLanguage.EN) {
                SafeRemoteImage(
                    imageUrl = "https://awideg.app/broken.jpg",
                    fallbackRes = R.drawable.ic_awideg_emblem,
                    contentDescription = "Fallback dish image",
                    isOnline = true,
                    loader = imageLoader
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Fallback dish image").assertIsDisplayed()

        // 5. External web maps fallback returns false safely when offline and no native geo: app exists
        assertFalse(openExternalMaps(app, 33.5731, -7.5898, "Dar Zellige", isOnline = false))
    }

    @Test
    fun `retry behavior is bounded with exponential backoff and avoids retry loops`() = runBlocking {
        var nowMs = 10_000L
        val downloaderCalls = AtomicInteger(0)
        MapTileStore.resetForTesting(
            customDownloader = { _, _ ->
                downloaderCalls.incrementAndGet()
                NetworkFetchResult.Failure(NetworkErrorReason.TIMEOUT, retryable = true, message = "Timeout")
            },
            customClock = { nowMs }
        )

        // Attempt 1 (note: MapTileStore calls primary + fallback URL per attempt = 2 downloader calls)
        assertEquals(TileLoadOutcome.FAILED, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        val callsAfterFirstAttempt = downloaderCalls.get()
        assertTrue(callsAfterFirstAttempt > 0)

        // Immediate call inside 2_000ms backoff window -> SKIPPED_BACKOFF with 0 extra network calls
        assertEquals(TileLoadOutcome.SKIPPED_BACKOFF, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        assertEquals(callsAfterFirstAttempt, downloaderCalls.get())

        // Advance past 2_000ms -> Attempt 2
        nowMs += 2_001L
        assertEquals(TileLoadOutcome.FAILED, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        val callsAfterSecondAttempt = downloaderCalls.get()
        assertTrue(callsAfterSecondAttempt > callsAfterFirstAttempt)

        // Immediate call inside 6_000ms backoff window -> SKIPPED_BACKOFF with 0 extra network calls
        assertEquals(TileLoadOutcome.SKIPPED_BACKOFF, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        assertEquals(callsAfterSecondAttempt, downloaderCalls.get())

        // Advance past 6_000ms -> Attempt 3 (maxRetries = 3)
        nowMs += 6_001L
        assertEquals(TileLoadOutcome.FAILED, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        val callsAfterThirdAttempt = downloaderCalls.get()
        assertTrue(callsAfterThirdAttempt > callsAfterSecondAttempt)

        // Even far in the future, retry limit stops automatic loops (0 more calls until connectivity reset)
        nowMs += 60_000L
        assertEquals(TileLoadOutcome.FAILED, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        assertEquals(callsAfterThirdAttempt, downloaderCalls.get())

        // Connectivity restored resets retry counter cleanly
        MapTileStore.onConnectivityRestored()
        assertEquals(TileLoadOutcome.FAILED, MapTileStore.ensureTile(15, 200, 200, darkStyle = true, isOnline = true))
        assertTrue(downloaderCalls.get() > callsAfterThirdAttempt)

        // Verify same bounded backoff on RemoteImageLoader
        var imgClock = 1_000L
        val imgAttempts = AtomicInteger(0)
        val loader = RemoteImageLoader(
            maxRetries = 2,
            backoffScheduleMs = longArrayOf(0L, 1_500L),
            clock = { imgClock },
            fetcher = { _, _ ->
                imgAttempts.incrementAndGet()
                NetworkFetchResult.Failure(NetworkErrorReason.HTTP_ERROR, httpCode = 503, retryable = true)
            }
        )
        assertTrue(loader.load("https://awideg.app/a.png", isOnline = true) is NetworkFetchResult.Failure)
        assertEquals(1, imgAttempts.get())
        // Backoff active -> skipped without invoking fetcher
        assertTrue(loader.load("https://awideg.app/a.png", isOnline = true) is NetworkFetchResult.Failure)
        assertEquals(1, imgAttempts.get())
        // Advance clock -> Attempt 2
        imgClock += 1_501L
        assertTrue(loader.load("https://awideg.app/a.png", isOnline = true) is NetworkFetchResult.Failure)
        assertEquals(2, imgAttempts.get())
        // Limit reached -> no more loops
        imgClock += 30_000L
        assertTrue(loader.load("https://awideg.app/a.png", isOnline = true) is NetworkFetchResult.Failure)
        assertEquals(2, imgAttempts.get())
    }

    @Test
    fun `offline mode preserves local Rider preferences, theme, notifications, and Room persistence across restart`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val offlineObserver = FakeConnectivityObserver(initialOnline = false)
        val (store1, vm) = createTrackedViewModel(app, offlineObserver)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }

        try {
            waitUntil(waitForCompose = false) {
                !vm.uiState.value.isOnline &&
                    vm.uiState.value.notifications.isNotEmpty()
            }

            // 1. Profile, language, dark theme, and notification preference updates work offline
            assertTrue(vm.updateProfile("Youssef Rider", "youssef@awideg.ma", "+212 6 70-11-22-33"))
            vm.setLanguage(AppLanguage.AR)
            vm.setDarkMode(false)
            waitUntil(waitForCompose = false) {
                vm.uiState.value.preferences.fullName == "Youssef Rider" &&
                    vm.uiState.value.preferences.language == AppLanguage.AR &&
                    !vm.uiState.value.preferences.darkMode
            }

            // 2. Local Room notification persistence and read state work offline
            val repo = AwidegRepository(app)
            runBlocking {
                repo.pushNotification(
                    AppNotification(
                        id = "notif_offline_check",
                        title = "Saved offline",
                        body = "Persisted locally",
                        type = NotificationType.SYSTEM,
                        createdAtMillis = System.currentTimeMillis() + 5_000L
                    )
                )
            }
            waitUntil(waitForCompose = false) {
                vm.uiState.value.notifications.any { it.id == "notif_offline_check" }
            }
            vm.markNotificationRead("notif_offline_check")
            waitUntil(waitForCompose = false) {
                vm.uiState.value.notifications.first { it.id == "notif_offline_check" }.isRead
            }

            // 3. Simulate restart still offline -> preferences, theme, and notifications persist
            job.cancel()
            store1.clear()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(60)
            shadowOf(Looper.getMainLooper()).idle()
            RiderDatabase.resetForTesting()
            val (store2, vmRestart) = createTrackedViewModel(app, FakeConnectivityObserver(initialOnline = false))
            @Suppress("OPT_IN_USAGE")
            val restartJob = GlobalScope.launch(Dispatchers.Main.immediate) { vmRestart.uiState.collect {} }
            try {
                waitUntil(waitForCompose = false) {
                    vmRestart.uiState.value.notifications.any { it.id == "notif_offline_check" && it.isRead } &&
                        vmRestart.uiState.value.preferences.fullName == "Youssef Rider"
                }
                assertFalse(vmRestart.uiState.value.isOnline)
                assertEquals("Youssef Rider", vmRestart.uiState.value.preferences.fullName)
                assertEquals(AppLanguage.AR, vmRestart.uiState.value.preferences.language)
                assertFalse(vmRestart.uiState.value.preferences.darkMode)
                assertTrue(vmRestart.uiState.value.notifications.first { it.id == "notif_offline_check" }.isRead)
            } finally {
                restartJob.cancel()
                store2.clear()
                shadowOf(Looper.getMainLooper()).idle()
            }
        } finally {
            job.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
