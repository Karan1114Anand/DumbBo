package com.dumbbo.app

import android.service.notification.NotificationListenerService

/**
 * Held only so the user can grant notification access, which lets the Walkman read the active media
 * sessions. It deliberately does not read or touch notifications.
 */
class DumbBoNotificationListener : NotificationListenerService()
