package com.findback.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.notifications.NotificationContent
import com.findback.app.presentation.profile.CommunityBadges
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationBadgesUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun capture(name: String) = compose.runOnIdle {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/qa/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)}
        bitmap.recycle()
    }
    @Test fun emptyInboxHasReadableMessageAndNoReadAction() {
        compose.setContent {FindBackTheme(language = "vi") {NotificationContent(AppState(ready = true, currentUserId = "member"), {}, {}, {})}}
        compose.onNodeWithText("Thông báo").assertIsDisplayed()
        compose.onNodeWithText("Chưa có thông báo mới").assertIsDisplayed()
        compose.onAllNodesWithText("Đọc tất cả").assertCountEquals(0)
        capture("notifications-empty-vi")
    }
    @Test fun notificationsKeepRoutesAndReadAllWithLongText() {
        val title = "Có gợi ý phù hợp với chiếc ví bạn đang tìm"
        val now = System.currentTimeMillis()
        val state = AppState(ready = true, currentUserId = "member", notifications = listOf(
        AppNotification(id = "match", userId = "member", title = title, body = "Một bài đăng mới có đặc điểm tương đồng với đồ vật của bạn. Hãy đối chiếu các chi tiết trước khi gửi yêu cầu nhận đồ.", route = "match/one", createdAt = now),
        AppNotification(id = "chat", userId = "member", title = "Bạn có tin nhắn mới", body = "Mở cuộc trò chuyện để thống nhất nơi trả đồ an toàn.", route = "chat/one", read = true, createdAt = now-3600000),
        AppNotification(id = "qr", userId = "member", title = "Có người tìm thấy đồ của bạn", body = "Người nhặt được đã quét thẻ QR để liên hệ.", route = "protected", createdAt = now-7200000),
        AppNotification(id = "foreign", userId = "another", title = "Private notification")))
        var route = ""
        var read = 0
        compose.setContent {FindBackTheme(language = "vi") {NotificationContent(state, {}, {route = it}, {read++})}}
        compose.onNodeWithText(title).assertIsDisplayed().performClick()
        assertEquals("match/one", route)
        compose.onNodeWithText("Đọc tất cả").assertIsDisplayed().performClick()
        assertEquals(1, read)
        compose.onAllNodesWithText("Private notification").assertCountEquals(0)
        capture("notifications-vi")
    }
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi") fun largeTextInboxStillScrollsToLastNotification() {
        val now = System.currentTimeMillis()
        val state = AppState(ready = true, currentUserId = "member", notifications = (0..59).map {AppNotification(id = "notice-$it", userId = "member", title = "Thông báo số $it", body = "Nội dung thông báo dài có thể xuống nhiều dòng và vẫn đọc được đầy đủ.", route = "home", createdAt = now-it*60000L)})
        compose.setContent {val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)) {FindBackTheme(language = "vi") {NotificationContent(state, {}, {}, {}, readAllEnabled = false)}}}
        compose.onNodeWithText("Đọc tất cả").assertIsNotEnabled()
        compose.onNodeWithText("Thông báo số 0").assertIsDisplayed()
        capture("notifications-large-text-vi")
        compose.onNode(hasScrollAction()).performScrollToIndex(59)
        compose.onNodeWithText("Thông báo số 59").assertIsDisplayed()
    }
    @Test fun badgeNamesAndProgressFitWithMixedAchievements() {
        val user = User(id = "member", successfulReturns = 8, trustScore = 90)
        compose.setContent {FindBackTheme(language = "vi") {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {SectionTitle("Rewards & badges")
                    CommunityBadges(user)}}}
        compose.onNodeWithText("Huy hiệu cộng đồng").assertIsDisplayed()
        compose.onAllNodesWithText("Đã đạt").assertCountEquals(2)
        compose.onNodeWithText("Thành viên xuất sắc").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("8 / 50 lần hoàn trả").assertIsDisplayed()
        capture("community-badges-vi")
    }
    @Test fun darkLargeTextPreservesTrustRequirement() {
        val user = User(id = "member", successfulReturns = 3, trustScore = 69)
        compose.setContent {val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)) {FindBackTheme(dark = true, language = "vi") {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {SectionTitle("Rewards & badges")
                        CommunityBadges(user)}}}}
        compose.onAllNodesWithText("Đã đạt").assertCountEquals(1)
        compose.onNodeWithText("Người nhặt đồ uy tín").assertIsDisplayed()
        compose.onNodeWithText("3 / 3 lần hoàn trả · uy tín 70+").assertIsDisplayed()
        compose.onNodeWithText("Thành viên xuất sắc").performScrollTo().assertIsDisplayed()
        capture("community-badges-dark-large-text-vi")
    }
}
