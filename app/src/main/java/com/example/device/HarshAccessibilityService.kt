package com.example.device

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owner-authorized Accessibility Service for screen context understanding and global Android actions.
 * Strictly skips password fields and only operates when explicitly enabled in Android Settings.
 */
class HarshAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotBlank()) {
            _activePackage.value = pkg
        }
        val root = rootInActiveWindow ?: return
        val collected = mutableListOf<String>()
        extractVisibleText(root, collected, maxItems = 18)
        if (collected.isNotEmpty()) {
            _screenSummary.value = collected.joinToString(" • ").take(600)
        }
    }

    override fun onInterrupt() {
        // Respect system interruption cleanly
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    private fun extractVisibleText(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        maxItems: Int
    ) {
        if (node == null || out.size >= maxItems) return
        // Never read password fields
        if (node.isPassword) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrBlank() && text.length in 2..100 && !out.contains(text)) {
            out.add(text)
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxItems) break
            extractVisibleText(node.getChild(i), out, maxItems)
        }
    }

    companion object {
        @Volatile
        private var instance: HarshAccessibilityService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activePackage = MutableStateFlow("")
        val activePackage: StateFlow<String> = _activePackage.asStateFlow()

        private val _screenSummary = MutableStateFlow("Enable Accessibility Service to inspect active screen context.")
        val screenSummary: StateFlow<String> = _screenSummary.asStateFlow()

        fun performOwnerGlobalAction(action: String): Boolean {
            val svc = instance ?: return false
            val code = when (action.uppercase()) {
                "BACK" -> GLOBAL_ACTION_BACK
                "HOME" -> GLOBAL_ACTION_HOME
                "RECENTS" -> GLOBAL_ACTION_RECENTS
                "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
                "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
                "SCREENSHOT" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    GLOBAL_ACTION_TAKE_SCREENSHOT
                } else return false
                else -> return false
            }
            return svc.performGlobalAction(code)
        }
    }
}
