# ReelGuard

**Watch a Reel a friend sent in an Instagram DM, then return to the chat—without getting pulled into the endless Reels feed.**

ReelGuard is a local-only, native Kotlin Android companion app built around Android's `AccessibilityService`. It does not modify Instagram, require root, or use any backend or Instagram API.

---

## Current Status

- **Target verified:** Google Pixel 8a, Android 17 (SDK 37), Instagram `453.0.0.57.79` (`en`)
- **General Reels Blocker (M2):** **Verified & active** — blocks Instagram's Reels viewer from the Reels tab, Home feed, Explore, and Profile routes.
- **DM-Shared Reels (M3):** **Experimental & active** — uses a tight 2,000 ms transition window from a visible DM thread containing a shared-Reel card (`CompatibilityProfile.PIXEL_8A_IG_453`). See [M1 Probe Findings](#m1-probe-findings--dm-guard-limitations) below for exact caveats.
- **Build & tests:** `testDebugUnitTest`, `lintDebug`, and `assembleDebug` passing after persisted mute-restore hardening (`13974a0`); tested on-device on Pixel 8a.

---

## How It Works

### 1. General Reels Blocking
- When `clips_viewer_view_pager` or `clips_media_component` is **visible to the user** (`isVisibleToUser == true`) without a valid DM transition:
  - ReelGuard displays a centered **Reels feed blocked** overlay (`TYPE_ACCESSIBILITY_OVERLAY`) that consumes all touch/swipe gestures underneath.
  - Media audio (`AudioManager.STREAM_MUSIC`) is muted while the blocker is on screen (only if it wasn't already muted by the user) and automatically unmuted when you tap **Back to chat**, switch apps, lock the screen, or open a guarded DM Reel.
  - **Persisted mute recovery:** `GuardPreferences.mutedMediaStream` records when ReelGuard muted `STREAM_MUSIC` and clears it immediately on unmute, so if Android kills the service mid-block, `GuardAccessibilityService.onServiceConnected()` and `MainActivity.onResume()` automatically restore the stream.
  - Off-screen preloaded tabs inside Instagram's `swipeable_tab_view_pager` are ignored via `isVisibleToUser` so the Home feed, DMs, Stories, and normal posts stay usable.
  - Selectors remain **exact resource IDs** (no speculative substring matching) to avoid false positives; if an Instagram update renames a view ID, re-run the built-in M1 probe to capture the updated ID.

### 2. Experimental DM-Shared Reel Guard
- When **Allow DM-shared Reels (experimental)** is enabled:
  - Opening a DM thread containing `thread_fragment_container` / `message_list` and a shared-Reel card (`message_content_portrait_xma_container`) opens a **2,000 ms** single-use transition window (`PENDING_DM_REEL`).
  - Leaving the chat to Inbox/Home immediately revokes the pending window.
  - Opening the Reel viewer within that window enters `DM_REEL_GUARDED`:
    - Displays a compact **Shared Reel locked | Back** pill at the top of the screen over a transparent full-screen touch-blocking layer so you can watch the video clearly with audio on, while swiping to the next Reel or tapping recommendations is blocked.
    - Tapping **Back** triggers a debounced `GLOBAL_ACTION_BACK` back to the conversation and clears the guard.

### 3. State Machine (`GuardStateMachine`)

```text
OUTSIDE_INSTAGRAM
  -> NORMAL_INSTAGRAM       [InstagramForeground]
  -> VERIFIED_CHAT          [VerifiedChatVisible]
  -> PENDING_DM_REEL        [VerifiedSharedReelActivated (4s) or ExperimentalDmCardTransition (2s)]
  -> DM_REEL_GUARDED        [ReelViewerRecognized with valid single-use permission]
  -> VERIFIED_CHAT          [Back / UserReturnedToChat; overlay cleared]

Recognised Reel viewer without valid DM permission -> BLOCKED_REEL (overlay + audio mute)
Leave blocked viewer to non-Reel screen            -> NORMAL_INSTAGRAM (overlay cleared + unmute)
Leave Instagram / disable / screen lock / interrupt -> OUTSIDE_INSTAGRAM (clear all)
```

---

## M1 Probe Findings & DM Guard Limitations

On-device probing on **Google Pixel 8a / Android 17 (SDK 37) / Instagram `453.0.0.57.79`** (27 November 2026) established:

| Signal | Status | Notes |
| --- | --- | --- |
| DM conversation | **PASS** | `thread_fragment_container`, `message_list`, `message_content_portrait_xma_container` |
| Shared-Reel card tap (`VIEW_CLICKED`) | **FAIL** | Tapping `message_content_portrait_xma_container` does not emit `TYPE_VIEW_CLICKED` |
| Native Reel viewer | **PASS** | `clips_viewer_view_pager`, `clips_media_component` (`isVisibleToUser == true`) |
| Content-change marker (`uniqueId`) | **FAIL** | `AccessibilityNodeInfo.uniqueId` is `null` on all nodes (`uniqueIdNodes=0`) |

Because `VIEW_CLICKED` and `uniqueId` are unavailable on this Instagram build:
- Experimental DM mode cannot prove that the Reel viewer came specifically from tapping the shared card (vs. another action inside that chat within 2 seconds).
- It cannot detect automatic advancement to a second Reel if auto-scroll is enabled in Instagram (manual swipes are blocked by the touch guard).
- See [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) for the full compatibility record.

---

## Privacy & Safety Guarantees

- **No `INTERNET` permission** — nothing ever leaves your phone.
- **No analytics, crash reporting, ads, login, or backend.**
- **Zero private content inspection:** `InstagramScreenClassifier` and `CompatibilityProbe` only read `viewIdResourceName` and `isVisibleToUser`—never `node.text`, `contentDescription`, usernames, captions, message bodies, or screenshots.
- **Opt-in local diagnostics & M1 probe:** Store only sanitized timestamps, event types, state transitions, and `com.instagram.android:id/...` resource names locally; exported only when you tap **Export**.
- **Voluntary focus tool:** No device-admin, anti-uninstall, or permission bypasses. Disabling Accessibility or uninstalling works normally at any time.
- See [docs/PRIVACY.md](docs/PRIVACY.md) for details.

---

## Architecture & Repository Layout

```text
app/src/main/java/app/reelguard/
├── accessibility/
│   └── GuardAccessibilityService.kt   # Event filtering, screen-lock receiver, lifecycle
├── detection/
│   ├── CompatibilityProfile.kt        # Device/build selector profiles (UNVERIFIED, PIXEL_8A_IG_453)
│   ├── CompatibilityProbe.kt          # Opt-in sanitized M1 resource-ID probe
│   └── InstagramScreenClassifier.kt   # Resource-ID-only visible-node classifier
├── diagnostics/
│   └── LocalDiagnostics.kt            # Opt-in sanitized state-transition log (max 100 entries)
├── domain/
│   └── GuardStateMachine.kt           # Pure deterministic policy state machine
├── overlay/
│   └── ReelOverlayController.kt       # Centered blocker + mute, compact DM pill + touch guard
└── ui/
    ├── GuardPreferences.kt            # Local SharedPreferences toggles
    └── MainActivity.kt                # Consent-first Material 3 dashboard + export/clear actions
```

Additional documentation:
- [docs/PLAN.md](docs/PLAN.md) — Original prototype plan, milestones, and acceptance criteria
- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) — Target device profile and M1 probe findings
- [docs/PRIVACY.md](docs/PRIVACY.md) — Privacy rules and diagnostic boundaries
- [docs/TESTING.md](docs/TESTING.md) — Build and on-device testing checklist
- [docs/android.yml](docs/android.yml) — GitHub Actions CI template (copy to `.github/workflows/android.yml` if CI is desired)

---

## Build, Test & Install

### Prerequisites
- **JDK 17** (e.g. Android Studio's `jbr`)
- **Android SDK Platform 35** (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 29`)
- **USB debugging** enabled on your Android phone for local installation (Google Play Protect blocks sideloading Accessibility apps via messaging apps)

### Build, Lint & Unit Tests (Windows PowerShell)

```powershell
cd C:\PROJECTS\REELGUARD\Reelguard
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat --no-daemon testDebugUnitTest lintDebug assembleDebug
```

### Install on Device via ADB

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

### First-Time Phone Setup
1. Open **ReelGuard**, read the Accessibility disclosure, and check the consent box.
2. Tap **Open Accessibility settings** and enable **ReelGuard protection**.
3. Return to ReelGuard and turn on **Enable Reel protection** (and optionally **Allow DM-shared Reels (experimental)**).
