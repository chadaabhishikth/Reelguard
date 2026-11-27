package app.reelguard.detection

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Narrowly scoped M1 compatibility probe.
 *
 * Records only sanitized Instagram UI metadata (event type, clicked resource ID,
 * visible `com.instagram.android` resource IDs, and whether API 33+ `uniqueId`
 * markers are present). Never reads or stores `text`, `contentDescription`,
 * usernames, captions, message bodies, or raw `uniqueId` values.
 */
class CompatibilityProbe(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private var lastContentChangedAtMs = 0L

    fun record(
        eventType: Int,
        root: AccessibilityNodeInfo?,
        clickedNode: AccessibilityNodeInfo?,
    ) {
        if (root == null) return
        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) return

        val now = System.currentTimeMillis()
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (now - lastContentChangedAtMs < CONTENT_CHANGED_THROTTLE_MS) return
            lastContentChangedAtMs = now
        }

        val visibleIds = linkedSetOf<String>()
        var uniqueIdCount = 0
        collectVisibleMetadata(root, visibleIds) { hasUniqueId ->
            if (hasUniqueId) uniqueIdCount++
        }

        val prioritizedIds = visibleIds
            .sortedByDescending { id ->
                PRIORITY_KEYWORDS.any { keyword -> id.contains(keyword, ignoreCase = true) }
            }
            .take(MAX_IDS_PER_EVENT)
            .joinToString(separator = ",")
            .ifEmpty { "none" }

        val clickedId = clickedNode?.viewIdResourceName
            ?.takeIf { it.startsWith(INSTAGRAM_ID_PREFIX) }
            ?: "none"

        val timestamp = timestampFormat.format(Date(now))
        val entry =
            "$timestamp event=${eventTypeName(eventType)} " +
                "clickedId=$clickedId uniqueIdNodes=$uniqueIdCount visibleIds=[$prioritizedIds]"

        val entries = loadEntries().takeLast(MAX_ENTRIES - 1) + entry
        preferences.edit().putStringSet(KEY_ENTRIES, entries.toSet()).apply()
    }

    fun exportText(appVersionName: String, appVersionCode: Int): String {
        val header = buildString {
            appendLine("ReelGuard M1 Compatibility Probe")
            appendLine("App: $appVersionName ($appVersionCode)")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("---")
        }
        val entries = loadEntries()
        return if (entries.isEmpty()) {
            header + "(no probe events recorded)"
        } else {
            header + entries.joinToString(separator = "\n")
        }
    }

    fun clear() {
        preferences.edit().remove(KEY_ENTRIES).apply()
    }

    private fun loadEntries(): List<String> =
        preferences.getStringSet(KEY_ENTRIES, emptySet()).orEmpty().sorted()

    private fun collectVisibleMetadata(
        node: AccessibilityNodeInfo,
        resourceIds: MutableSet<String>,
        onUniqueIdCheck: (Boolean) -> Unit,
    ) {
        if (node.isVisibleToUser) {
            val viewId = node.viewIdResourceName
            if (viewId != null && viewId.startsWith(INSTAGRAM_ID_PREFIX)) {
                resourceIds.add(viewId.removePrefix(INSTAGRAM_ID_PREFIX))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                onUniqueIdCheck(node.uniqueId != null)
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            collectVisibleMetadata(child, resourceIds, onUniqueIdCheck)
            child.recycle()
        }
    }

    private fun eventTypeName(eventType: Int): String = when (eventType) {
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW_STATE_CHANGED"
        AccessibilityEvent.TYPE_WINDOWS_CHANGED -> "WINDOWS_CHANGED"
        AccessibilityEvent.TYPE_VIEW_CLICKED -> "VIEW_CLICKED"
        AccessibilityEvent.TYPE_VIEW_SCROLLED -> "VIEW_SCROLLED"
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "WINDOW_CONTENT_CHANGED"
        else -> "EVENT_$eventType"
    }

    private companion object {
        const val PREFERENCES_NAME = "compatibility_probe"
        const val KEY_ENTRIES = "entries"
        const val MAX_ENTRIES = 20
        const val MAX_IDS_PER_EVENT = 12
        const val CONTENT_CHANGED_THROTTLE_MS = 2_500L
        const val INSTAGRAM_ID_PREFIX = "com.instagram.android:id/"
        val PRIORITY_KEYWORDS = listOf("direct", "thread", "message", "chat", "reel", "clips", "media", "card", "video")
        val timestampFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
    }
}
