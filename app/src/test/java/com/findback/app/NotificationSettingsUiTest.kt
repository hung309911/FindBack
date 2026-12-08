package com.findback.app

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.findback.app.core.network.NetworkMonitor
import com.findback.app.core.ui.FindBackTheme
import com.findback.app.core.ui.Page
import com.findback.app.data.local.*
import com.findback.app.data.remote.SupabaseTransport
import com.findback.app.domain.model.AppState
import com.findback.app.domain.repository.*
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.settings.PhoneNotificationControls
import com.google.gson.JsonObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import android.graphics.Bitmap
import android.graphics.Canvas

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationSettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Before fun setup(){
        WorkManagerTestInitHelper.initializeTestWorkManager(compose.activity, Configuration.Builder().setExecutor(java.util.concurrent.Executor{it.run()}).build())
        compose.activity.getSharedPreferences("device_notifications_v1", 0).edit().clear().commit()
        compose.activity.getSharedPreferences("supabase_push_v1", 0).edit().clear().commit()
        SupabaseTransport::class.java.getDeclaredField("session").apply{isAccessible = true}.set(null, JsonObject().apply{add("user", JsonObject().apply{addProperty("id", "member")})})
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun cleanup(){DeviceNotifications.signOut(compose.activity)
        SupabaseTransport::class.java.getDeclaredField("session").apply{isAccessible = true}.set(null, null)}
    private fun show(){
        val repo = object:FindBackRepository by FakeRepository(){override suspend fun initialize(){}}
        val vm = AppViewModel(repo, SettingsStore(compose.activity), NetworkMonitor(compose.activity))
        compose.setContent{FindBackTheme(language = "vi"){Page("Cài đặt", {}){PhoneNotificationControls(AppState(ready = true, currentUserId = "member"), vm)}}}
    }
    @Test fun userCanPostNotificationAndOpenTheExactAndroidChannelSettings(){
        DeviceNotifications.activate(compose.activity, "member", emptyList())
        com.findback.app.data.remote.SupabasePush.binding(compose.activity)?.let{com.findback.app.data.remote.SupabasePush.mark(compose.activity, it, com.findback.app.data.remote.PushPhase.READY)}
        show()
        compose.onNodeWithText("Đã bật cho tài khoản này.").assertIsDisplayed()
        compose.onNodeWithText("Đã kết nối thông báo đẩy.").assertIsDisplayed()
        compose.onNodeWithText("Thử thông báo đẩy").assertExists()
        compose.onNodeWithText("Kiểm tra thông báo").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, compose.activity.getSystemService(NotificationManager::class.java).activeNotifications.size)
        compose.onNodeWithText("Âm thanh và biểu ngữ").performScrollTo().performClick()
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(DeviceNotifications.CHANNEL, intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        compose.runOnIdle{val v = compose.activity.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            val f = File("build/outputs/qa/notification-settings-1-4-2.png")
            f.parentFile?.mkdirs()
            f.outputStream().use{b.compress(Bitmap.CompressFormat.PNG, 100, it)}
            b.recycle()}
    }
    @Test fun blockedPermissionIsExplainedBeforeUserRunsTheCheck(){
        shadowOf(compose.activity.application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        DeviceNotifications.activate(compose.activity, "member", emptyList())
        show()
        compose.onNodeWithText("Android đang chặn thông báo FindBack.").assertIsDisplayed()
        compose.onNodeWithText("Kiểm tra thông báo").performScrollTo().assertIsNotEnabled()
    }
}
