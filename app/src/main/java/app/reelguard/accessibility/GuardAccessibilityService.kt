package app.reelguard.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.reelguard.detection.CompatibilityProbe
import app.reelguard.detection.CompatibilityProfile
import app.reelguard.detection.InstagramScreenClassifier
import app.reelguard.diagnostics.LocalDiagnostics
import app.reelguard.domain.GuardCommand
import app.reelguard.domain.GuardSignal
import app.reelguard.domain.GuardState
import app.reelguard.domain.GuardStateMachine
import app.reelguard.overlay.ReelOverlayController
import app.reelguard.ui.GuardPreferences

/**
 * Local-only Android accessibility service. It observes foreground package changes only
 * to remove an existing guard when Instagram is left. Accessibility trees are opened
 * only for Instagram and only after a compatibility profile has been verified.
 */
class GuardAccessibilityService : AccessibilityService() {
    private lateinit var preferences: GuardPreferences
    private lateinit var diagnostics: LocalDiagnostics
    private lateinit var probe: CompatibilityProbe
    private lateinit var classifier: InstagramScreenClassifier
    private lateinit var overlay: ReelOverlayController
    private val activeProfile = CompatibilityProfile.PIXEL_8A_IG_453
    private val stateMachine = GuardStateMachine(
        experimentalDmTransitionWindowMs = activeProfile.experimentalDmTransitionWindowMs
            .takeIf { it > 0L }
            ?: GuardStateMachine.DEFAULT_EXPERIMENTAL_TRANSITION_WINDOW_MS,
    )
    private var guardedContentFingerprint: String? = null
    private var lastBackRequestAtMs = 0L
    private var screenLockReceiverRegistered = false

    private val screenLockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF && ::overlay.isInitialized) {
                handle(GuardSignal.ScreenLocked)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        preferences = GuardPreferences(this)
        diagnostics = LocalDiagnostics(this)
        probe = CompatibilityProbe(this)
        classifier = InstagramScreenClassifier(activeProfile)
        overlay = ReelOverlayController(this, preferences, ::requestBoundedBack)
        // Recover from an OS kill mid-block so STREAM_MUSIC never stays stuck muted.
        overlay.clear()
        if (!screenLockReceiverRegistered) {
            registerReceiver(screenLockReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenLockReceiverRegistered = true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::preferences.isInitialized) return

        val packageName = event.packageName?.toString()
        // Ignore events from ReelGuard's own overlay window so adding the overlay
        // does not look like leaving Instagram and cause a remove/re-add blink loop.
        if (packageName == this.packageName) return

        if (packageName != INSTAGRAM_PACKAGE) {
            if (packageName != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                handle(GuardSignal.NonInstagramForeground)
            }
            return
        }

        if (!preferences.protectionEnabled) {
            handle(GuardSignal.ProtectionDisabled)
            if (!preferences.probeEnabled) return
        } else {
            handle(GuardSignal.InstagramForeground)
        }

        val shouldInspectForEnforcement =
            preferences.protectionEnabled && classifier.isGeneralBlockingReady()
        if (!shouldInspectForEnforcement && !preferences.probeEnabled) return

        val root = rootInActiveWindow ?: return
        val clickedNode = if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) event.source else null
        try {
            // Accessibility events can race with an app switch. Do not inspect a tree
            // whose active root no longer belongs to Instagram.
            val rootPackage = root.packageName?.toString()
            if (rootPackage != INSTAGRAM_PACKAGE) {
                if (rootPackage != null && rootPackage != this.packageName) {
                    handle(GuardSignal.NonInstagramForeground)
                }
                return
            }

            if (preferences.probeEnabled) {
                probe.record(event.eventType, root, clickedNode)
            }

            // No policy decisions are made until a profile contains a tested Reel selector.
            if (!shouldInspectForEnforcement) return

            val signals = classifier.classify(
                root = root,
                clickedNode = clickedNode,
                eventType = event.eventType,
                dmModeEnabled = preferences.dmModeEnabled,
            )
            signals.forEach { signal ->
                handle(signal)
                if (signal == GuardSignal.ReelViewerRecognized && activeProfile.contentChangeDetectionVerified) {
                    evaluateGuardedContent(root)
                }
            }
            if (
                stateMachine.state == GuardState.DM_REEL_GUARDED &&
                GuardSignal.ReelViewerRecognized !in signals
            ) {
                // Missing viewer evidence during an exception is also an uncertainty.
                handle(GuardSignal.GuardedReelContentChanged)
            }
        } finally {
            clickedNode?.recycle()
            root?.recycle()
        }
    }

    override fun onInterrupt() {
        if (::overlay.isInitialized) {
            handle(GuardSignal.ServiceStopped)
        }
    }

    override fun onDestroy() {
        if (screenLockReceiverRegistered) {
            runCatching { unregisterReceiver(screenLockReceiver) }
            screenLockReceiverRegistered = false
        }
        if (::overlay.isInitialized) {
            handle(GuardSignal.ServiceStopped)
        }
        super.onDestroy()
    }

    private fun evaluateGuardedContent(root: AccessibilityNodeInfo?) {
        if (stateMachine.state != GuardState.DM_REEL_GUARDED) return

        val fingerprint = classifier.contentFingerprint(root)
        if (fingerprint == null) {
            // A DM exception is fail-closed when the profile cannot confirm that the
            // viewer remains on the originally allowed content.
            guardedContentFingerprint = null
            handle(GuardSignal.GuardedReelContentChanged)
            return
        }

        val previousFingerprint = guardedContentFingerprint
        if (previousFingerprint == null) {
            guardedContentFingerprint = fingerprint
        } else if (previousFingerprint != fingerprint) {
            guardedContentFingerprint = null
            handle(GuardSignal.GuardedReelContentChanged)
        }
    }

    private fun handle(signal: GuardSignal) {
        val command = stateMachine.dispatch(signal)
        if (signal in CLEAR_FINGERPRINT_SIGNALS || stateMachine.state != GuardState.DM_REEL_GUARDED) {
            guardedContentFingerprint = null
        }
        render(command)
        if (preferences.diagnosticsEnabled) {
            diagnostics.record(signal, stateMachine.state, command)
        }
    }

    private fun render(command: GuardCommand) {
        when (command) {
            GuardCommand.NO_CHANGE -> Unit
            GuardCommand.CLEAR_OVERLAY -> overlay.clear()
            GuardCommand.SHOW_BLOCKER -> overlay.showBlockedViewer()
            GuardCommand.SHOW_DM_GUARD -> overlay.showDmGuard()
        }
    }

    private fun requestBoundedBack() {
        val now = System.currentTimeMillis()
        if (now - lastBackRequestAtMs < BACK_REQUEST_DEBOUNCE_MS) return
        lastBackRequestAtMs = now
        // The overlay remains until a verified screen change or app exit removes it.
        // This avoids repeated automatic Back actions and does not trap system controls.
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private companion object {
        const val INSTAGRAM_PACKAGE = "com.instagram.android"
        const val BACK_REQUEST_DEBOUNCE_MS = 750L
        val CLEAR_FINGERPRINT_SIGNALS = setOf(
            GuardSignal.NonInstagramForeground,
            GuardSignal.ServiceStopped,
            GuardSignal.ProtectionDisabled,
            GuardSignal.ScreenLocked,
            GuardSignal.UserReturnedToChat,
        )
    }
}
