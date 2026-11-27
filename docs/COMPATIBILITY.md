# Compatibility profile and phone-test gate

**Current state:** General Reels blocking is **verified** for Google Pixel 8a / Android 17 (SDK 37) / Instagram `453.0.0.57.79` (`CompatibilityProfile.PIXEL_8A_IG_453`). The DM-shared Reel exception is **experimental only** (not fully verified; see M1 findings below).

## Target under investigation

| Field | Value |
| --- | --- |
| Phone | Google Pixel 8a |
| Android | 17 (SDK 37) |
| Instagram version name | `453.0.0.57.79` |
| Instagram version code | Not recorded |
| Instagram interface language | `en` |
| Standard Instagram app | Yes (`com.instagram.android`) |
| Navigation/display/auto-scroll settings | Standard |

## M1 on-device probe findings (27 November 2026)

1. **Open DM conversation (`PASS`):** `com.instagram.android:id/thread_fragment_container`, `com.instagram.android:id/message_list`, and `com.instagram.android:id/message_content_portrait_xma_container` are reliably visible in an open DM thread containing a shared Reel card.
2. **Shared-Reel card click (`FAIL`):** Tapping `message_content_portrait_xma_container` did **not** emit `AccessibilityEvent.TYPE_VIEW_CLICKED`. Instagram transitioned directly from `thread_fragment_container` (`18:48:01.252`) to `clips_viewer_view_pager` (`18:48:02.883`, ~1.63s).
3. **Native Reel viewer (`PASS`):** `com.instagram.android:id/clips_viewer_view_pager` and `com.instagram.android:id/clips_media_component` (filtered to `isVisibleToUser == true` so preloaded off-screen tabs inside `swipeable_tab_view_pager` do not false-positive on Home).
4. **Non-content change marker (`FAIL`):** `AccessibilityNodeInfo.uniqueId` returned `null` on all nodes (`uniqueIdNodes=0`), so automatic advancement to a second Reel cannot be detected via `uniqueId`.

### Experimental DM guard trade-off

- Because conditions 2 and 4 failed, `CompatibilityProfile.PIXEL_8A_IG_453` keeps `contentChangeDetectionVerified = false` and `isDmExceptionVerified = false`.
- As an **opt-in experimental** focus aid (`Allow DM-shared Reels (experimental)`), ReelGuard gates `DM_REEL_GUARDED` on a tight **2,000 ms** transition window from a visible DM thread containing both `thread_fragment_container` and `message_content_portrait_xma_container` into the Reel viewer, and revokes any pending transition immediately if the user leaves the thread to Inbox/Home (`UnknownInstagramScreen`).
- **Known limitations of experimental DM mode:** It cannot verify that the Reel viewer was opened specifically from tapping the shared card vs. another action inside that chat within 2s, and it cannot detect auto-advance if auto-scroll is enabled in Instagram. Manual swipes and recommendation taps are blocked by the `DM_REEL_GUARDED` touch-consuming overlay.

Instagram frequently changes its native interface. A selector that works on one build, language, display scale, or account state may fail on another. Each profile is tied to the observed configuration and must be re-tested after an Instagram update.

## Required evidence before a profile is added

A reviewer must confirm, on the target phone, all of the following without collecting message text or screenshots:

1. A structural indicator reliably identifies an open conversation.
2. A **click event on a shared-Reel card**, not merely the card being visible, can be identified.
3. A structural indicator reliably identifies the native Reel viewer from each relevant entry route.
4. A non-content fingerprint is available and changes reliably when Instagram switches to another Reel, including automatic advancement.

The first three can enable a **general Reel blocker** only after a specific test profile is reviewed. The DM exception needs all four conditions. If condition 2 or 4 is weak, the DM exception remains disabled. A recent chat visit is never sufficient authority for a Reel.

## Profile rules

A future profile may include only stable, app-owned resource IDs, roles, and structural relationships. It must not include message text, captions, names, account identifiers, or content copied from a conversation. It must document:

- exact device, Android version, Instagram version name/code, language, navigation mode, display/font scaling, and relevant auto-scroll settings;
- selectors and the routes tested;
- observed misses, false positives, and the 20-session DM test result; and
- the date tested and expiry/retest conditions.

Do not set `contentChangeDetectionVerified = true` until automatic and manual content changes have both been observed to invalidate the transient fingerprint.
