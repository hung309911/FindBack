package com.findback.app
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.findback.app.core.ui.FindBackTheme
import com.findback.app.domain.repository.DemoData
import com.findback.app.domain.usecase.MockAIMatchingService
import com.findback.app.presentation.auth.LoginContent
import com.findback.app.presentation.home.HomeContent
import com.findback.app.presentation.profile.ProfileScreen
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun capture(name: String) {
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            check(view.width>0 && view.height>0)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val target = File("build/outputs/qa/$name.png")
            target.parentFile?.mkdirs()
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    @Test fun loginValidatesAndAcceptsCredentials() {
        var email = ""
        var error = ""
        compose.setContent { FindBackTheme { LoginContent(onSubmit = {_, e, _ -> email = e}, onError = {error = it}) } }
        compose.onNodeWithText("Sign in", substring = false).performClick()
        assertTrue(error.isNotBlank())
        compose.onNodeWithText("Email").performTextInput("hung@findback.demo")
        compose.onNodeWithText("Password", substring = false).performTextInput("FindBack123!")
        compose.onNodeWithText("Sign in", substring = false).performClick()
        assertEquals("hung@findback.demo", email)
        capture("login")
    }
    @Test fun homeActionsAndMatchesRender() {
        val demo = DemoData.state()
        val state = demo.copy(currentUserId = "hung", matches = MockAIMatchingService().findMatches(demo.items))
        var route = ""
        compose.setContent { FindBackTheme { HomeContent(state, true, {route = it}, {}) } }
        compose.onNodeWithText("Report Lost").performClick()
        assertEquals("create/LOST", route)
        compose.onNodeWithText("View match").assertExists()
        capture("home")
    }
    @Test fun darkProfileRenders() { val state = DemoData.state().copy(currentUserId = "hung")
        compose.setContent { FindBackTheme(dark = true) { ProfileScreen(state, {}) } }
        compose.onNodeWithText("Hung Nguyen").assertExists()
        capture("profile-dark") }
}
