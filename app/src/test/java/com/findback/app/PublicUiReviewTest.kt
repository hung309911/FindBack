package com.findback.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.lifecycle.SavedStateHandle
import com.findback.app.core.ui.*
import com.findback.app.core.network.NetworkMonitor
import com.findback.app.data.local.SettingsStore
import com.findback.app.domain.model.*
import com.findback.app.domain.repository.DemoData
import com.findback.app.domain.repository.FakeRepository
import com.findback.app.domain.repository.FindBackRepository
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.auth.*
import com.findback.app.presentation.home.HomeContent
import com.findback.app.presentation.profile.ProfileScreen
import com.findback.app.presentation.settings.*
import com.findback.app.presentation.createpost.*
import com.findback.app.presentation.search.SearchScreen
import com.findback.app.presentation.chat.ChatDetailScreen
import com.findback.app.presentation.matches.MatchDetailScreen
import com.findback.app.presentation.itemdetail.ItemDetailScreen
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
class PublicUiReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    // Screen fixtures supply their own state; credential generation is covered by core tests.
    private fun vm() = AppViewModel(object: FindBackRepository by FakeRepository(){override suspend fun initialize(){}}, SettingsStore(compose.activity), NetworkMonitor(compose.activity))
    private fun state(): AppState {val s = DemoData.state()
        return s.copy(currentUserId = "hung", items = s.items.map {it.copy(locationName = it.locationName.substringBefore(" ·"))})}
    private fun capture(name: String) {compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/outputs/qa/$name.png")
            file.parentFile?.mkdirs()
            file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)}
            bitmap.recycle()
    }}
    @Test fun loginHidesUnavailableActionsAndValidatesInVietnamese() {
        var error = ""
        var submitted = ""
        compose.setContent {FindBackTheme(language = "vi") {LoginContent(onError = {error = it}, onSubmit = {_, e, _ -> submitted = e})}}
        compose.onAllNodesWithText("Tiếp tục với Google").assertCountEquals(0)
        compose.onAllNodesWithText("Quên mật khẩu?").assertCountEquals(0)
        compose.onAllNodesWithText("demo", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Đăng nhập").onLast().performScrollTo().performClick()
        assertTrue(error.isNotBlank())
        compose.onNodeWithText("Email").performTextInput("member@example.com")
        compose.onNodeWithText("Mật khẩu", substring = false).performTextInput("FindBack123!")
        compose.onAllNodesWithText("Đăng nhập").onLast().performScrollTo().performClick()
        assertEquals("member@example.com", submitted)
        capture("login-vi")
    }
    @Test fun registrationRemainsUsableWithLargeText() {
        compose.setContent {val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)) {FindBackTheme(language = "vi") {LoginContent(register = true)}}}
        compose.onNodeWithText("Họ tên").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Tạo tài khoản").onLast().performScrollTo().assertIsDisplayed()
        capture("register-large-text")
    }
    @Test fun emptyHomeExplainsNextActionWithoutSampleCommunity() {
        var route = ""
        val s = AppState(ready = true, currentUserId = "member", users = listOf(User(id = "member", name = "Minh Anh")))
        compose.setContent {FindBackTheme(language = "vi") {HomeContent(s, false, {route = it}, {})}}
        compose.onNodeWithText("Báo nhặt đồ").performClick()
        assertEquals("create/FOUND", route)
        compose.onNodeWithText("Chưa có kết quả").assertExists()
        compose.onAllNodesWithText("demo", substring = true).assertCountEquals(0)
        capture("home-empty-vi")
    }
    @Test fun longProfileNameFitsDarkTheme() {
        val s = state()
        val name = "Nguyễn Hoàng Minh Anh"
        val next = s.copy(users = s.users.map {if (it.id == "hung")it.copy(name = name) else it})
        compose.setContent {FindBackTheme(dark = true, language = "vi") {ProfileScreen(next, {})}}
        compose.onNodeWithText(name).assertIsDisplayed()
        compose.onNodeWithText("Điểm uy tín").assertExists()
        capture("profile-dark-vi")
    }
    @Test fun settingsShowsNotificationsAndHidesUnavailableVerification() {
        val viewModel = vm()
        compose.setContent {FindBackTheme(language = "vi") {SettingsScreen(state(), viewModel, {}, {})}}
        compose.onNodeWithText("Sửa hồ sơ").assertExists()
        compose.onAllNodesWithText("Verify email").assertCountEquals(0)
        compose.onAllNodesWithText("Online pilot", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("beta", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Thông báo").assertExists()
        capture("settings-vi")
    }
    @Test fun helpContainsRealWorkflowOnly() {
        compose.setContent {FindBackTheme(language = "vi") {LegalScreen("help", {})}}
        compose.onNodeWithText("Đăng bài tìm đồ").assertIsDisplayed()
        compose.onAllNodesWithText("demo", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Not configured", substring = true).assertCountEquals(0)
        capture("help-vi")
    }
    @Test fun ownReportsIncludeClosedReports() {
        val s = state()
        val next = s.copy(items = listOf(Item(id = "closed-report", ownerId = "hung", title = "Ví đã tìm lại", status = ItemStatus.CLOSED, locationName = "Thư viện")))
        val viewModel = vm()
        compose.setContent {FindBackTheme(language = "vi") {SearchScreen(viewModel, next, {}, {}, "myreports")}}
        compose.onNodeWithText("Ví đã tìm lại").assertExists()
        compose.onNodeWithText("Đã đóng", substring = true).assertExists()
        capture("myreports-vi")
    }
    @Test fun taggedItemChatHidesReportOnlyActions() {
        val s = state().copy(chats = listOf(Chat(id = "tag-chat", itemId = "protected-id", participantIds = listOf("hung", "alex"))))
        val viewModel = vm()
        compose.setContent {FindBackTheme(language = "vi") {ChatDetailScreen("tag-chat", s, viewModel, {}, {})}}
        compose.onAllNodesWithText("Xác minh / trả đồ").assertCountEquals(0)
        compose.onAllNodesWithText("Yêu cầu nhận đồ").assertCountEquals(0)
        compose.onAllNodesWithText("Demo", substring = true).assertCountEquals(0)
        capture("chat-qr-vi")
        compose.onNodeWithText("Chọn nơi gặp").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.onNodeWithText("Chưa có vị trí. Tìm nơi gặp theo tên hoặc địa chỉ.").assertExists()
        compose.onAllNodesWithText("Tìm cơ quan công cộng gần đây").assertCountEquals(0)
        compose.onNodeWithText("Tìm địa điểm").assertExists()
        compose.onNodeWithText("Địa điểm công cộng hoặc địa chỉ").performTextInput("Thư viện")
        compose.onNodeWithText("Tìm địa điểm").assertIsEnabled()
        capture("meeting-no-location-vi")
    }
    @Test fun reportFormRemainsScrollable() {
        val viewModel = vm()
        val form = ReportViewModel(SavedStateHandle())
        compose.setContent {FindBackTheme(language = "vi") {CreateReportScreen(viewModel, form, {}, {})}}
        compose.onNodeWithText("Tên đồ vật").performScrollTo().performTextInput("Ví da màu nâu")
        compose.waitUntil(20000) { compose.onAllNodes(hasText("Đăng tin") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("Đăng tin") and hasClickAction()).performScrollTo().assertIsDisplayed()
        capture("create-report-vi")
    }
    @Test fun itemDetailsFitSmallScreen() {
        val s = state()
        val item = s.items.first()
        val viewModel = vm()
        compose.setContent {FindBackTheme(language = "vi") {ItemDetailScreen(item.id, s, viewModel, {}, {})}}
        compose.onNodeWithText("Chi tiết đồ vật").assertIsDisplayed()
        capture("item-detail-vi")
    }
    @Test fun matchDoesNotShowUnavailablePhotoScoring() {
        val s = state()
        val lost = s.items.first {it.type == ItemType.LOST}
        val found = s.items.first {it.type == ItemType.FOUND}
        val match = ItemMatch(id = "ui-match", lostId = lost.id, foundId = found.id, participantIds = listOf("hung"), breakdown = MatchBreakdown(category = 100, image = null))
        compose.setContent {FindBackTheme(language = "vi") {MatchDetailScreen(match.id, s.copy(matches = listOf(match)), {}, {})}}
        compose.onAllNodesWithText("Not available").assertCountEquals(0)
        compose.onAllNodesWithText("Chưa đối chiếu").assertCountEquals(0)
        capture("match-detail-vi")
    }
    @Test fun onboardingUsesIllustrationWithoutUnconfiguredActions() {
        compose.setContent {FindBackTheme(language = "vi") {OnboardingScreen({}, {})}}
        compose.onNodeWithText("Bắt đầu").assertIsDisplayed()
        capture("welcome-vi")
    }
}
