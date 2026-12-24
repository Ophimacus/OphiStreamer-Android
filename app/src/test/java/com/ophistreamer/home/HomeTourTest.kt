package com.ophistreamer.home

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.ophistreamer.linkcheck.WifiStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HomeTourTest {
    @Test
    fun tourAutoStartsOnlyAfterOnboardingAndStopsOnceCompleted() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        assertFalse(OnboardingActivity.isDone(ctx))
        assertFalse(HomeTourPrefs.isTourDone(ctx))
        assertFalse(HomeTourPrefs.shouldAutoStart(ctx))

        OnboardingActivity.markDone(ctx)
        assertTrue(HomeTourPrefs.shouldAutoStart(ctx))

        HomeTourPrefs.markTourDone(ctx)
        assertTrue(HomeTourPrefs.isTourDone(ctx))
        assertFalse(HomeTourPrefs.shouldAutoStart(ctx))

        HomeTourPrefs.resetTour(ctx)
        assertTrue(HomeTourPrefs.shouldAutoStart(ctx))
    }

    @Test
    fun tourStepsWalkForwardBackwardAndOpenQuickMenuOnItsStep() {
        assertNull(TourStep.prev(TourStep.entries.first()))
        assertNull(TourStep.next(TourStep.entries.last()))

        var cur: TourStep? = TourStep.entries.first()
        var visited = 0
        while (cur != null) {
            assertTrue(cur.title.isNotBlank())
            assertTrue(cur.body.isNotBlank())
            visited++
            val next = TourStep.next(cur)
            if (next != null) assertEquals(cur, TourStep.prev(next))
            cur = next
        }
        assertEquals(TourStep.entries.size, visited)
        assertTrue(TourStep.QUICK_MENU.opensQuickMenu)
        assertFalse(TourStep.HERO_PLAY.opensQuickMenu)
        assertNotNull(TourStep.QUICK_MENU.target)
    }

    @Test
    fun onboardingNetworkEvaluationHandlesHotspotHomeWifiAndGuestModes() {
        val offline = WifiStatus(connected = false)
        val wifi5 = WifiStatus(connected = true, frequencyMhz = 5220)
        val wifi24 = WifiStatus(connected = true, frequencyMhz = 2437)

        val hostHotspot = OnboardingNetworkState.evaluate(guest = false, hotspotOn = true, wifi = offline)
        assertTrue(hostHotspot.ready)
        assertFalse(hostHotspot.isWarning)

        val hostHome5 = OnboardingNetworkState.evaluate(guest = false, hotspotOn = false, wifi = wifi5)
        assertTrue(hostHome5.ready)
        assertFalse(hostHome5.isWarning)
        assertTrue(hostHome5.label.contains("5 GHz"))

        val hostHome24 = OnboardingNetworkState.evaluate(guest = false, hotspotOn = false, wifi = wifi24)
        assertTrue(hostHome24.ready)
        assertTrue(hostHome24.isWarning)

        val hostOffline = OnboardingNetworkState.evaluate(guest = false, hotspotOn = false, wifi = offline)
        assertFalse(hostOffline.ready)
        assertTrue(hostOffline.isWarning)

        val guestReady = OnboardingNetworkState.evaluate(guest = true, hotspotOn = false, wifi = wifi5)
        assertTrue(guestReady.ready)
        assertFalse(guestReady.isWarning)

        val guestOffline = OnboardingNetworkState.evaluate(guest = true, hotspotOn = true, wifi = offline)
        assertFalse(guestOffline.ready)
    }

    @Test
    fun offlineProductGuideCoversSetupFeaturesAndFixes() {
        assertEquals(listOf("Setup", "Features", "Fixes"), ProductGuideContent.tabs)
        assertTrue(ProductGuideContent.setup.size >= 4)
        assertTrue(ProductGuideContent.features.size >= 4)
        assertTrue(ProductGuideContent.fixes.size >= 4)
        for (entry in ProductGuideContent.setup + ProductGuideContent.features + ProductGuideContent.fixes) {
            assertTrue(entry.title.isNotBlank())
            assertTrue(entry.detail.isNotBlank())
        }
    }
}
