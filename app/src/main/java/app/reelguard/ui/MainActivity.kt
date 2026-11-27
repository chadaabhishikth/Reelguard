package app.reelguard.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.reelguard.BuildConfig
import app.reelguard.R
import app.reelguard.accessibility.GuardAccessibilityService
import app.reelguard.detection.CompatibilityProbe
import app.reelguard.detection.CompatibilityProfile
import app.reelguard.diagnostics.LocalDiagnostics
import com.google.android.material.materialswitch.MaterialSwitch

/** Plain View-based setup dashboard. No account, network, or runtime permissions exist. */
class MainActivity : AppCompatActivity() {
    private lateinit var preferences: GuardPreferences
    private lateinit var diagnostics: LocalDiagnostics
    private lateinit var probe: CompatibilityProbe
    private lateinit var protectionSwitch: MaterialSwitch
    private lateinit var diagnosticsSwitch: MaterialSwitch
    private lateinit var dmModeSwitch: MaterialSwitch
    private lateinit var probeSwitch: MaterialSwitch
    private lateinit var serviceStatus: TextView
    private lateinit var compatibilityStatus: TextView
    private lateinit var protectionSummary: TextView
    private lateinit var consent: CheckBox
    private lateinit var accessibilitySettingsButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        preferences = GuardPreferences(this)
        diagnostics = LocalDiagnostics(this)
        probe = CompatibilityProbe(this)

        protectionSwitch = findViewById(R.id.protection_switch)
        diagnosticsSwitch = findViewById(R.id.diagnostics_switch)
        dmModeSwitch = findViewById(R.id.dm_mode_switch)
        probeSwitch = findViewById(R.id.probe_switch)
        serviceStatus = findViewById(R.id.service_status)
        compatibilityStatus = findViewById(R.id.compatibility_status)
        protectionSummary = findViewById(R.id.protection_summary)
        consent = findViewById(R.id.accessibility_consent)
        accessibilitySettingsButton = findViewById(R.id.open_accessibility_settings)

        protectionSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.protectionEnabled = enabled
            updateProtectionSummary(enabled)
        }
        diagnosticsSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.diagnosticsEnabled = enabled
        }
        probeSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.probeEnabled = enabled
        }
        consent.setOnCheckedChangeListener { _, accepted ->
            accessibilitySettingsButton.isEnabled = accepted && !isAccessibilityServiceEnabled()
        }
        accessibilitySettingsButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.export_probe_button).setOnClickListener {
            sharePlainText(
                subject = getString(R.string.compatibility_probe_title),
                body = probe.exportText(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            )
        }
        findViewById<Button>(R.id.clear_probe_button).setOnClickListener {
            probe.clear()
            Toast.makeText(this, R.string.probe_cleared, Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.export_diagnostics_button).setOnClickListener {
            val entries = diagnostics.exportText()
            if (entries.isBlank()) {
                Toast.makeText(this, R.string.no_diagnostics, Toast.LENGTH_SHORT).show()
            } else {
                val report = buildString {
                    appendLine("ReelGuard Local Diagnostics")
                    appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("---")
                    append(entries)
                }
                sharePlainText(getString(R.string.diagnostics_label), report)
            }
        }
        findViewById<Button>(R.id.clear_diagnostics_button).setOnClickListener {
            diagnostics.clear()
            Toast.makeText(this, R.string.diagnostics_cleared, Toast.LENGTH_SHORT).show()
        }

        val activeProfile = CompatibilityProfile.PIXEL_8A_IG_453
        val dmAvailable = activeProfile.isDmExceptionVerified || activeProfile.isDmExceptionExperimental
        compatibilityStatus.text = if (activeProfile.isGeneralBlockingVerified) {
            getString(R.string.compatibility_general_only, activeProfile.instagramVersionName)
        } else {
            getString(R.string.compatibility_unverified)
        }

        dmModeSwitch.isEnabled = dmAvailable
        dmModeSwitch.visibility = View.VISIBLE
        if (activeProfile.isDmExceptionExperimental && !activeProfile.isDmExceptionVerified) {
            findViewById<TextView>(R.id.dm_mode_summary).setText(R.string.dm_mode_summary_experimental)
        }
        dmModeSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.dmModeEnabled = enabled
        }
    }

    override fun onResume() {
        super.onResume()
        restoreMediaMuteIfNeeded()
        refreshStatus()
    }

    private fun restoreMediaMuteIfNeeded() {
        if (!preferences.mutedMediaStream) return
        preferences.mutedMediaStream = false
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        runCatching {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        }
    }

    private fun refreshStatus() {
        val serviceEnabled = isAccessibilityServiceEnabled()
        serviceStatus.setText(if (serviceEnabled) R.string.service_enabled else R.string.service_disabled)

        protectionSwitch.setOnCheckedChangeListener(null)
        protectionSwitch.isChecked = preferences.protectionEnabled
        protectionSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.protectionEnabled = enabled
            updateProtectionSummary(enabled)
        }
        updateProtectionSummary(preferences.protectionEnabled)

        diagnosticsSwitch.setOnCheckedChangeListener(null)
        diagnosticsSwitch.isChecked = preferences.diagnosticsEnabled
        diagnosticsSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.diagnosticsEnabled = enabled
        }

        probeSwitch.setOnCheckedChangeListener(null)
        probeSwitch.isChecked = preferences.probeEnabled
        probeSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.probeEnabled = enabled
        }

        val activeProfile = CompatibilityProfile.PIXEL_8A_IG_453
        val dmAvailable = activeProfile.isDmExceptionVerified || activeProfile.isDmExceptionExperimental
        dmModeSwitch.setOnCheckedChangeListener(null)
        dmModeSwitch.isEnabled = dmAvailable
        dmModeSwitch.isChecked = dmAvailable && preferences.dmModeEnabled
        if (!dmAvailable) {
            preferences.dmModeEnabled = false
        }
        dmModeSwitch.setOnCheckedChangeListener { _, enabled ->
            preferences.dmModeEnabled = enabled
        }
        accessibilitySettingsButton.isEnabled = consent.isChecked && !serviceEnabled
    }

    private fun sharePlainText(subject: String, body: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        startActivity(Intent.createChooser(shareIntent, subject))
    }

    private fun updateProtectionSummary(enabled: Boolean) {
        protectionSummary.setText(
            if (enabled) R.string.protection_enabled_summary else R.string.protection_disabled_summary,
        )
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val component = ComponentName(this, GuardAccessibilityService::class.java)
        return manager
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { info ->
                info.resolveInfo.serviceInfo.packageName == component.packageName &&
                    info.resolveInfo.serviceInfo.name == component.className
            }
    }
}
