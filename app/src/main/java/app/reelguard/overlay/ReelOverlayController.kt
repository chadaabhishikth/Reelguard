package app.reelguard.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.reelguard.R
import app.reelguard.ui.GuardPreferences

/**
 * Accessibility-owned overlays for the two policy outcomes. They are removed whenever
 * protection ends, the service stops, or another app comes to the foreground.
 */
class ReelOverlayController(
    private val service: AccessibilityService,
    private val preferences: GuardPreferences,
    private val onBackRequested: () -> Unit,
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audioManager = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var overlay: View? = null
    private var currentMode: OverlayMode? = null

    fun showBlockedViewer() {
        if (overlay != null && currentMode == OverlayMode.BLOCKED) return
        muteMediaIfNeeded()
        showOverlay(
            mode = OverlayMode.BLOCKED,
            title = service.getString(R.string.blocked_reels_title),
            summary = service.getString(R.string.blocked_reels_summary),
            darkenFully = true,
        )
    }

    fun showDmGuard() {
        if (overlay != null && currentMode == OverlayMode.DM_GUARD) return
        unmuteMediaIfNeeded()
        showOverlay(
            mode = OverlayMode.DM_GUARD,
            title = service.getString(R.string.shared_reel_title),
            summary = service.getString(R.string.shared_reel_summary),
            darkenFully = false,
        )
    }

    fun clear() {
        unmuteMediaIfNeeded()
        val view = overlay ?: return
        overlay = null
        currentMode = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun showOverlay(
        mode: OverlayMode,
        title: String,
        summary: String,
        darkenFully: Boolean,
    ) {
        clearViewOnly()

        val root = FrameLayout(service).apply {
            // Consume all touches and scroll/drag gestures across the viewer area while
            // still letting the child Back button receive clicks.
            isClickable = true
            isFocusable = false
            setOnTouchListener { _, _ -> true }
            setBackgroundColor(if (darkenFully) Color.rgb(18, 18, 20) else Color.TRANSPARENT)
        }

        val card = if (mode == OverlayMode.DM_GUARD) {
            buildCompactDmPill(title)
        } else {
            buildFullBlockedCard(title, summary)
        }

        val cardParams = if (mode == OverlayMode.DM_GUARD) {
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                setMargins(dp(16), dp(10), dp(16), 0)
            }
        } else {
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ).apply {
                setMargins(dp(24), 0, dp(24), 0)
            }
        }

        root.addView(card, cardParams)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setTitle("ReelGuard overlay")
        }

        if (runCatching { windowManager.addView(root, params) }.isSuccess) {
            overlay = root
            currentMode = mode
        }
    }

    private fun buildCompactDmPill(title: String): LinearLayout =
        LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(0xD91E1E24.toInt())
            }
            addView(
                label(title, 13, Color.WHITE).apply {
                    setPadding(0, 0, dp(10), 0)
                },
            )
            addView(
                Button(service).apply {
                    text = service.getString(R.string.back_to_chat_short)
                    textSize = 12f
                    minHeight = 0
                    minimumHeight = 0
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    setOnClickListener { onBackRequested() }
                },
            )
        }

    private fun buildFullBlockedCard(title: String, summary: String): LinearLayout =
        LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.rgb(38, 38, 44))
            }
            addView(label(title, 20, Color.WHITE))
            addView(
                label(summary, 15, 0xFFDADAE2.toInt()).apply {
                    setPadding(0, dp(8), 0, dp(12))
                },
            )
            addView(
                Button(service).apply {
                    text = service.getString(R.string.back_to_chat)
                    setOnClickListener { onBackRequested() }
                },
            )
        }

    private fun clearViewOnly() {
        val view = overlay ?: return
        overlay = null
        currentMode = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun muteMediaIfNeeded() {
        if (preferences.mutedMediaStream) return
        if (!audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
            runCatching {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                preferences.mutedMediaStream = true
            }
        }
    }

    private fun unmuteMediaIfNeeded() {
        if (!preferences.mutedMediaStream) return
        preferences.mutedMediaStream = false
        runCatching {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        }
    }

    private fun label(text: String, sizeSp: Int, color: Int): TextView =
        TextView(service).apply {
            this.text = text
            textSize = sizeSp.toFloat()
            setTextColor(color)
        }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).toInt()

    private enum class OverlayMode {
        BLOCKED,
        DM_GUARD,
    }
}
