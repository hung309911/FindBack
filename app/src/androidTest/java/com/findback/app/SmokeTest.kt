package com.findback.app
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.findback.app.core.ui.FindBackTheme
import com.findback.app.presentation.auth.LoginContent
import org.junit.Rule
import org.junit.Test
class SmokeTest {
    @get:Rule val compose = createComposeRule()
    @Test fun loginShowsDemoAndPrivacyActions() { compose.setContent { FindBackTheme { LoginContent() } }
        compose.onNodeWithText("Explore demo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Privacy Policy").performScrollTo().assertIsDisplayed() }
}
