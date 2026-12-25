package com.antigravity.ekobag.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class CapturedNotification(
    val appName: String,
    val title: String,
    val body: String
)

object NotificationBridge {
    private val _events = MutableSharedFlow<CapturedNotification>(extraBufferCapacity = 32)
    val events: SharedFlow<CapturedNotification> = _events.asSharedFlow()

    fun emit(appName: String, title: String, body: String) {
        _events.tryEmit(CapturedNotification(appName, title, body))
    }
}

class EkoNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        if (item.packageName == packageName || item.isOngoing) return
        val extras = item.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && body.isEmpty()) return

        val appName = runCatching {
            val ai = packageManager.getApplicationInfo(item.packageName, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(item.packageName.substringAfterLast('.'))

        NotificationBridge.emit(appName, title, body)
    }
}
