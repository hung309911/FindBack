package com.findback.app.data.remote

import com.findback.app.BuildConfig
import com.findback.app.data.local.DeviceNotifications
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives high-priority, data-only FCM push payloads dispatched by the Supabase
 * `findback-push` Edge Function and delegates account/binding verification to [SupabasePush].
 */
class MessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        if (BuildConfig.FCM_ENABLED) {
            SupabasePush.newToken(this, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (BuildConfig.SUPABASE_ENABLED && BuildConfig.FCM_ENABLED) {
            SupabasePush.receive(this, message.from, message.data)
        }
    }

    override fun onDeletedMessages() {
        if (BuildConfig.SUPABASE_ENABLED && BuildConfig.FCM_ENABLED) {
            SupabaseTransport.initialize(this)
            SupabaseTransport.currentUserId?.let { userId ->
                DeviceNotifications.syncNow(this, userId)
            }
        }
    }
}
