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
import com.findback.app.core.network.NetworkMonitor
import com.findback.app.core.ui.FindBackTheme
import com.findback.app.data.local.SettingsStore
import com.findback.app.domain.model.*
import com.findback.app.domain.repository.*
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.admin.*
import com.findback.app.presentation.profile.ProfileScreen
import com.findback.app.presentation.verification.VerificationScreen
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModerationReturnUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun vm(repo: FindBackRepository = FakeRepository()) = AppViewModel(repo, SettingsStore(compose.activity), NetworkMonitor(compose.activity))
    private fun state(admin: Boolean = false) = AppState(ready = true, currentUserId = "member", users = listOf(User(id = "member", name = "Quản trị FindBack")), isAdmin = admin)
    private fun report() = ModerationReport(id = "report-1", targetUserId = "target", targetName = "Thành viên bị báo cáo", targetTitle = "Ví da màu nâu tại thư viện", authorName = "Người gửi", reason = "Có dấu hiệu yêu cầu chuyển tiền trước khi trả đồ.", context = "Nhặt được ví ở thư viện. Liên hệ qua ứng dụng.", messages = listOf(ModerationMessage("Người gửi", "Xin vui lòng xác minh thông tin đồ vật trước khi hẹn gặp.", 1)))
    private fun capture(name: String) = compose.runOnIdle {
        val v = compose.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val file = File("build/outputs/qa/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use{b.compress(Bitmap.CompressFormat.PNG, 100, it)}
        b.recycle()
    }
    @Test fun completedHandoverHasDirectHomeActionBeforeOptionalReview() {
        val s = state().copy(items = listOf(Item(id = "item", title = "Ví đã trả lại")), claims = listOf(Claim(id = "claim", itemId = "item", claimantId = "member", finderId = "finder", status = ClaimStatus.COMPLETED)))
        val model = vm()
        var home = 0
        compose.setContent{FindBackTheme(language = "vi"){VerificationScreen("claim", s, model, {}, onHome = {home++})}}
        compose.onNodeWithText("Về Trang chủ").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, home)
        capture("return-home-vi")
    }
    @Test fun ordinaryMemberSeesAccessGuardInsteadOfModerationActions() {
        val model = vm()
        compose.setContent{FindBackTheme(language = "vi"){ModerationScreen(state(), model, {}, {})}}
        compose.onNodeWithText("Không có quyền truy cập").assertIsDisplayed()
        compose.onAllNodesWithText("Khóa tài khoản bị báo cáo").assertCountEquals(0)
    }
    @Test fun evidenceRemainsReadableAndScrollableWithLargeText() {
        compose.setContent{val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)){FindBackTheme(language = "vi"){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)){ModerationEvidence(report())}}}}
        compose.onNodeWithText(report().reason).assertIsDisplayed()
        capture("moderation-report-vi")
        compose.onNodeWithText(report().messages.single().text).performScrollTo().assertIsDisplayed()
    }
    @Test fun adminProfileContainsNativeModerationEntry() {
        var route = ""
        compose.setContent{FindBackTheme(language = "vi"){ProfileScreen(state(true)){route = it}}}
        compose.onNodeWithText("Quản trị báo cáo").performScrollTo().performClick()
        assertEquals("admin", route)
    }
    @Test fun banningRequiresReasonAndExplicitConfirmation() {
        val applied = AtomicReference<String?>(null)
        val repo = object: FindBackRepository by FakeRepository(){override suspend fun initialize(){}
            override suspend fun moderationDetail(reportId: String) = report()
            override suspend fun moderate(reportId: String, decision: String, note: String, days: Int){applied.set("$reportId:$decision:$note:$days")}}
        val model = vm(repo)
        compose.setContent{FindBackTheme(language = "vi"){ModerationDetailScreen("report-1", state(true), model, {})}}
        compose.waitUntil(20000){compose.onAllNodesWithText("Lý do quyết định").fetchSemanticsNodes().isNotEmpty() && !model.busy.value}
        compose.onNodeWithText("Khóa tài khoản bị báo cáo").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Lý do quyết định").performScrollTo().performTextInput("Đã đối chiếu nội dung báo cáo")
        compose.onNodeWithText("Khóa tài khoản bị báo cáo").performScrollTo().assertIsEnabled().performClick()
        assertNull(applied.get())
        capture("moderation-decision-vi")
        compose.onNodeWithText("Xác nhận").performClick()
        compose.waitUntil(20000){applied.get() != null}
        assertTrue(applied.get()!!.contains(":BAN:"))
        assertTrue(applied.get()!!.endsWith(":7"))
    }
}
