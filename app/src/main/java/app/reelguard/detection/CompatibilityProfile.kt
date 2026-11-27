package app.reelguard.detection

/**
 * A narrowly scoped, locally stored set of selectors that has been verified on one
 * Instagram build. The starter build intentionally ships with no verified selectors.
 *
 * Selectors may only describe stable UI metadata such as package-owned resource IDs,
 * view roles, and structural relationships. Captions, usernames, message bodies, and
 * any other user-generated text must never be used as selectors or written to disk.
 */
data class CompatibilityProfile(
    val instagramVersionName: String,
    val interfaceLanguageTag: String,
    val chatRootResourceIds: Set<String>,
    val sharedReelActivationResourceIds: Set<String>,
    val reelViewerResourceIds: Set<String>,
    val contentMarkerResourceIds: Set<String>,
    val contentChangeDetectionVerified: Boolean,
    val experimentalDmTransitionWindowMs: Long = 0L,
) {
    val isGeneralBlockingVerified: Boolean
        get() = instagramVersionName.isNotBlank() && reelViewerResourceIds.isNotEmpty()

    val isDmExceptionVerified: Boolean
        get() =
            isGeneralBlockingVerified &&
                chatRootResourceIds.isNotEmpty() &&
                sharedReelActivationResourceIds.isNotEmpty() &&
                contentMarkerResourceIds.isNotEmpty() &&
                contentChangeDetectionVerified

    val isDmExceptionExperimental: Boolean
        get() =
            isGeneralBlockingVerified &&
                chatRootResourceIds.isNotEmpty() &&
                sharedReelActivationResourceIds.isNotEmpty() &&
                experimentalDmTransitionWindowMs > 0L

    companion object {
        /**
         * Safe default: no Instagram screen is recognised until an on-device probe
         * has established selectors and content-change signals for the target build.
         */
        val UNVERIFIED = CompatibilityProfile(
            instagramVersionName = "",
            interfaceLanguageTag = "",
            chatRootResourceIds = emptySet(),
            sharedReelActivationResourceIds = emptySet(),
            reelViewerResourceIds = emptySet(),
            contentMarkerResourceIds = emptySet(),
            contentChangeDetectionVerified = false,
        )

        /**
         * M1-probed profile for Google Pixel 8a / Android 17 (SDK 37) / Instagram 453.0.0.57.79.
         *
         * General Reel viewer blocking is verified via visible Clips viewer resource IDs.
         * DM-shared Reel guard is enabled in **experimental** transition-window mode:
         * `thread_fragment_container` + `message_content_portrait_xma_container` are verified,
         * but `VIEW_CLICKED` is not emitted by the card and `uniqueIdNodes=0` on this build.
         */
        val PIXEL_8A_IG_453 = CompatibilityProfile(
            instagramVersionName = "453.0.0.57.79",
            interfaceLanguageTag = "en",
            chatRootResourceIds = setOf(
                "com.instagram.android:id/thread_fragment_container",
                "com.instagram.android:id/message_list",
            ),
            sharedReelActivationResourceIds = setOf(
                "com.instagram.android:id/message_content_portrait_xma_container",
            ),
            reelViewerResourceIds = setOf(
                "com.instagram.android:id/clips_viewer_view_pager",
                "com.instagram.android:id/clips_media_component",
            ),
            contentMarkerResourceIds = emptySet(),
            contentChangeDetectionVerified = false,
            experimentalDmTransitionWindowMs = 2_000L,
        )
    }
}
