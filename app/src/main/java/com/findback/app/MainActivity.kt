package com.findback.app
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.navigation.FindBackApp
import dagger.hilt.android.AndroidEntryPoint

data class NotificationOpen(val userId: String, val route: String, val nonce: Long)
@AndroidEntryPoint class MainActivity: ComponentActivity() {
    private val notification = mutableStateOf<NotificationOpen?>(null)
    private val tag = mutableStateOf<String?>(null)
    private fun readIntent(value: Intent?) {
        tag.value = value?.data?.takeIf {it.scheme == "findback" && it.host == "tag"}?.lastPathSegment?.takeIf {it.matches(Regex("[A-Za-z0-9_-]{1,160}"))}
        val route = DeviceNotifications.safeRoute(value?.getStringExtra(DeviceNotifications.ROUTE))
        val uid = value?.getStringExtra(DeviceNotifications.USER)
        val nonce = value?.getLongExtra("findback.notification.nonce", 0L) ?: 0L
        val event = if (nonce == 0L)System.nanoTime().also {value?.putExtra("findback.notification.nonce", it)} else nonce
        notification.value = if (route != null && !uid.isNullOrBlank())NotificationOpen(uid, route, event) else null
    }
    override fun onCreate(savedInstanceState: Bundle?) {super.onCreate(savedInstanceState)
        readIntent(intent)
        enableEdgeToEdge()
        setContent {FindBackApp(deepLinkToken = tag.value, notificationOpen = notification.value)}}
    override fun onNewIntent(intent: Intent) {super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)}
}
