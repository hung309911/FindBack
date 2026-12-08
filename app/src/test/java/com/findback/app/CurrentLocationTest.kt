package com.findback.app
import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.findback.app.presentation.map.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CurrentLocationTest {
    @Test fun rejectsOldFutureAndInvalidLocations() {
        val now = 300_000_000_000L
        val location = Location("gps").apply {latitude = 10.777
            longitude = 106.695
            accuracy = 30f
            elapsedRealtimeNanos = now-5_000_000_000L}
        assertTrue(CurrentLocation.usable(location, now))
        location.elapsedRealtimeNanos = now-121_000_000_000L
        assertFalse(CurrentLocation.usable(location, now))
        location.elapsedRealtimeNanos = now+1
        assertFalse(CurrentLocation.usable(location, now))
        location.elapsedRealtimeNanos = now
        location.latitude = Double.NaN
        assertFalse(CurrentLocation.usable(location, now))
    }
    @Test fun distinguishesDeniedPermission() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        try {CurrentLocation.get(context)
            fail("Permission should be required")} catch (e: LocationUnavailable) {assertEquals(LocationIssue.PERMISSION, e.issue)}
    }
    @Test fun distinguishesDisabledLocation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        Shadows.shadowOf(context.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        try {CurrentLocation.get(context)
            fail("Location should be enabled")} catch (e: LocationUnavailable) {assertEquals(LocationIssue.DISABLED, e.issue)}
    }
}
