package com.example

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.auth.FakeRiderAuthRepository
import com.example.data.auth.RiderAuthServiceProvider
import com.example.data.local.RiderDatabase
import com.example.navigation.RiderRoutes
import com.example.ui.components.openExternalMaps
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RealDeviceReadinessAuditTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        RiderAuthServiceProvider.setRepositoryForTesting(FakeRiderAuthRepository.activeRider())
        RiderDatabase.resetForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
        File(app.filesDir, "datastore").deleteRecursively()
    }

    @After
    fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(60)
        shadowOf(Looper.getMainLooper()).idle()
        val app = ApplicationProvider.getApplicationContext<Application>()
        RiderAuthServiceProvider.resetForTesting()
        RiderDatabase.resetForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
        File(app.filesDir, "datastore").deleteRecursively()
    }

    private fun waitIdle() {
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `manifest declares strictly least-privilege permissions and omits prohibited ones`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.packageManager.getPackageInfo(
                app.packageName,
                PackageManager.PackageInfoFlags.of((PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS).toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            app.packageManager.getPackageInfo(
                app.packageName,
                PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS
            )
        }

        val declared = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(Manifest.permission.INTERNET in declared)
        assertTrue(Manifest.permission.ACCESS_NETWORK_STATE in declared)
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in declared)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in declared)
        // Required for the location foreground service and its persistent "online" notification.
        assertTrue("android.permission.FOREGROUND_SERVICE" in declared)
        assertTrue("android.permission.FOREGROUND_SERVICE_LOCATION" in declared)
        assertTrue("android.permission.POST_NOTIFICATIONS" in declared)

        val prohibitedOrUnnecessary = listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.QUERY_ALL_PACKAGES"
        )
        prohibitedOrUnnecessary.forEach { perm ->
            assertFalse("Unexpected permission declared: $perm", perm in declared)
        }

        val providerAuthorities = pkgInfo.providers?.mapNotNull { it.authority }.orEmpty()
        assertFalse(providerAuthorities.contains("${app.packageName}.fileprovider"))
    }

    @Test
    fun `openExternalMaps resolves geo intent when maps app exists and falls back safely when missing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // No geo handler + offline -> returns false without crashing
        assertFalse(openExternalMaps(app, 33.589, -7.632, "Burger House", isOnline = false))

        // No geo handler + online -> opens OpenStreetMap https fallback
        assertTrue(openExternalMaps(app, 33.589, -7.632, "Burger House", isOnline = true))
        val webIntent = shadowOf(app).nextStartedActivity
        assertNotNull(webIntent)
        assertEquals(Intent.ACTION_VIEW, webIntent.action)
        assertTrue(webIntent.dataString!!.startsWith("https://www.openstreetmap.org/"))

        // Register geo handler -> prefers geo: intent directly
        val shadowPm = shadowOf(app.packageManager)
        val mapsComp = ComponentName("com.google.android.apps.maps", "com.google.android.maps.MapsActivity")
        shadowPm.addActivityIfNotPresent(mapsComp)
        val geoFilter = IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("geo")
        }
        shadowPm.addIntentFilterForActivity(mapsComp, geoFilter)

        assertTrue(openExternalMaps(app, 33.589, -7.632, "Burger House", isOnline = false))
        val geoIntent = shadowOf(app).nextStartedActivity
        assertNotNull(geoIntent)
        assertEquals(Intent.ACTION_VIEW, geoIntent.action)
        assertTrue(geoIntent.dataString!!.startsWith("geo:33.589,-7.632"))
    }

    @Test
    fun `MainActivity dismisses Welcome handles Rider BottomBar navigation and preserves state across recreate`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // 1. Wait for WelcomeScreen animation and dismiss it
            composeRule.mainClock.advanceTimeBy(3500L)
            waitIdle()
            composeRule.onNodeWithTag("welcome_get_started_btn")
                .assertIsEnabled()
                .performClick()
            waitIdle()

            // 2. Navigate across Rider BottomBar tabs
            composeRule.onNodeWithTag("nav_${RiderRoutes.HOME}").assertIsDisplayed()
            composeRule.onNodeWithTag("rider_home_screen").assertIsDisplayed()

            composeRule.onNodeWithTag("nav_${RiderRoutes.DELIVERIES}").performClick()
            waitIdle()
            composeRule.onNodeWithTag("rider_deliveries_screen").assertIsDisplayed()

            composeRule.onNodeWithTag("nav_${RiderRoutes.EARNINGS}").performClick()
            waitIdle()
            composeRule.onNodeWithTag("rider_earnings_screen").assertIsDisplayed()

            composeRule.onNodeWithTag("nav_${RiderRoutes.PROFILE}").performClick()
            waitIdle()
            composeRule.onNodeWithTag("profile_lazy_column").assertIsDisplayed()

            // 3. Recreate MainActivity (rotation / configuration change): Welcome must NOT reappear
            scenario.recreate()
            waitIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("welcome_get_started_btn").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("profile_lazy_column").assertIsDisplayed()

            // 4. Switch to Arabic RTL and verify Rider Home renders cleanly
            composeRule.onNodeWithTag("profile_lazy_column")
                .performScrollToNode(hasTestTag("lang_ar"))
            waitIdle()
            composeRule.onNodeWithTag("lang_ar").performClick()
            waitIdle()
            composeRule.onNodeWithTag("nav_${RiderRoutes.HOME}").performClick()
            waitIdle()
            composeRule.onNodeWithTag("rider_home_screen").assertIsDisplayed()
        }
    }
}
