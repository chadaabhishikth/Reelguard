package app.reelguard.detection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityProfileTest {
    @Test
    fun `unverified profile disables both general blocking and DM exception`() {
        assertFalse(CompatibilityProfile.UNVERIFIED.isGeneralBlockingVerified)
        assertFalse(CompatibilityProfile.UNVERIFIED.isDmExceptionVerified)
    }

    @Test
    fun `general blocking requires version name and reel viewer selector`() {
        val profile = CompatibilityProfile(
            instagramVersionName = "453.0.0.57.79",
            interfaceLanguageTag = "en",
            chatRootResourceIds = emptySet(),
            sharedReelActivationResourceIds = emptySet(),
            reelViewerResourceIds = setOf("com.instagram.android:id/clips_viewer"),
            contentMarkerResourceIds = emptySet(),
            contentChangeDetectionVerified = false,
        )

        assertTrue(profile.isGeneralBlockingVerified)
        assertFalse(profile.isDmExceptionVerified)
    }

    @Test
    fun `dm exception requires all four signals plus verified content change`() {
        val unverifiedContentChange = CompatibilityProfile(
            instagramVersionName = "453.0.0.57.79",
            interfaceLanguageTag = "en",
            chatRootResourceIds = setOf("com.instagram.android:id/thread_container"),
            sharedReelActivationResourceIds = setOf("com.instagram.android:id/reel_share_card"),
            reelViewerResourceIds = setOf("com.instagram.android:id/clips_viewer"),
            contentMarkerResourceIds = setOf("com.instagram.android:id/clips_media"),
            contentChangeDetectionVerified = false,
        )
        assertFalse(unverifiedContentChange.isDmExceptionVerified)

        val fullyVerified = unverifiedContentChange.copy(contentChangeDetectionVerified = true)
        assertTrue(fullyVerified.isDmExceptionVerified)
    }

    @Test
    fun `pixel 8a instagram 453 profile enables general blocking and experimental dm only`() {
        assertTrue(CompatibilityProfile.PIXEL_8A_IG_453.isGeneralBlockingVerified)
        assertFalse(CompatibilityProfile.PIXEL_8A_IG_453.isDmExceptionVerified)
        assertTrue(CompatibilityProfile.PIXEL_8A_IG_453.isDmExceptionExperimental)
    }
}
