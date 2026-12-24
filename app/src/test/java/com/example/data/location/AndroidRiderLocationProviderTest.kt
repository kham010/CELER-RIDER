package com.example.data.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.model.RiderAvailability
import com.example.domain.location.RiderLocationState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidRiderLocationProviderTest {

    @Test
    fun `missing permission reports PermissionMissing without touching availability preference`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        val provider = AndroidRiderLocationProvider(app)
        val permission = provider.checkPermissionStatus()
        assertFalse(permission.isAnyGranted)
        assertEquals(RiderLocationState.PermissionMissing, provider.refreshLocation())
        assertEquals(RiderAvailability.OFFLINE, PreferencesManager(app).getRiderAvailability())
    }

    @Test
    fun `granted permission with no last known location reports Unavailable`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(lm).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val provider = AndroidRiderLocationProvider(app)
        val permission = provider.checkPermissionStatus()
        assertTrue(permission.hasCoarseLocation)
        assertFalse(permission.hasFineLocation)
        assertEquals(RiderLocationState.Unavailable, provider.refreshLocation())
    }

    @Test
    fun `granted permission with last known location returns domain RiderCoordinates`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowOf(lm).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)

        val olderNetwork = Location(LocationManager.NETWORK_PROVIDER).apply {
            latitude = 33.5700
            longitude = -7.6000
            accuracy = 50f
            time = 10_000L
        }
        val fresherGps = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 33.5912
            longitude = -7.6324
            accuracy = 8f
            time = 25_000L
        }
        shadowOf(lm).setLastKnownLocation(LocationManager.NETWORK_PROVIDER, olderNetwork)
        shadowOf(lm).setLastKnownLocation(LocationManager.GPS_PROVIDER, fresherGps)

        val provider = AndroidRiderLocationProvider(app)
        val state = provider.refreshLocation()
        assertTrue(state is RiderLocationState.Available)
        val available = state as RiderLocationState.Available
        assertEquals(33.5912, available.coordinates.latitude, 0.0001)
        assertEquals(-7.6324, available.coordinates.longitude, 0.0001)
        assertEquals(8f, available.coordinates.accuracyMeters ?: 0f, 0.01f)
        assertEquals(25_000L, available.coordinates.capturedAtMillis)
        assertTrue(available.permissionStatus.hasFineLocation)
    }
}
