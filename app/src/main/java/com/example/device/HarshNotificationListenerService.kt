package com.example.device

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CapturedNotification(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val timestamp: Long
)

class HarshNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        val item = sbn.toCapturedNotification() ?: return
        val updated = (listOf(item) + _notifications.value.filterNot { it.key == item.key }).take(30)
        _notifications.value = updated
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (sbn == null) return
        _notifications.value = _notifications.value.filterNot { it.key == sbn.key }
    }

    private fun refreshActiveNotifications() {
        val current = try {
            activeNotifications?.mapNotNull { it.toCapturedNotification() }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        _notifications.value = current.sortedByDescending { it.timestamp }.take(30)
    }

    private fun StatusBarNotification.toCapturedNotification(): CapturedNotification? {
        val extras = notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && body.isBlank()) return null
        return CapturedNotification(
            key = key,
            packageName = packageName,
            title = title.ifBlank { packageName },
            text = body.take(240),
            timestamp = postTime
        )
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
        val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()
    }
}
