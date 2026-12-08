package com.findback.app
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = FindBackApplication::class, qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SupabaseStartupTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun startsWithWorkingEmailLoginOnly(){
        org.junit.Assume.assumeTrue(BuildConfig.SUPABASE_ENABLED)
        assertTrue(BuildConfig.SUPABASE_URL.startsWith("https://"))
        compose.mainClock.advanceTimeBy(1200)
        compose.waitUntil(20000){compose.onAllNodesWithText("Tôi đã có tài khoản").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("Tôi đã có tài khoản").assertIsDisplayed().performClick()
        compose.onNodeWithText("Email").assertExists()
        compose.onNodeWithText("Mật khẩu").assertExists()
        compose.onAllNodesWithText("Tiếp tục với Google").assertCountEquals(0)
        compose.onAllNodesWithText("Quên mật khẩu?").assertCountEquals(0)
        compose.onAllNodesWithText("thử nghiệm", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Explore demo").assertCountEquals(0)
        compose.runOnIdle {
            val v = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bitmap))
            val file = File("build/outputs/qa/login-supabase.png")
            file.parentFile?.mkdirs()
            file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)}
            bitmap.recycle()
        }
    }
}
