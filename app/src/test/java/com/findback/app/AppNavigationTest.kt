package com.findback.app
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = FindBackApplication::class, qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun demoCanOpenAndEnterAReport() {
        org.junit.Assume.assumeFalse("Demo configuration only", BuildConfig.SUPABASE_ENABLED)
        compose.mainClock.advanceTimeBy(1200)
        compose.waitUntil(20000) { compose.onAllNodesWithText("I already have an account").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("I already have an account").assertIsDisplayed().performClick()
        compose.onNodeWithText("Explore demo").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("Report Lost").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Report Lost").performClick()
        compose.onNodeWithText("Item title").performScrollTo().performTextInput("My black backpack")
        compose.onNodeWithText("My black backpack").assertExists()
    }
}
