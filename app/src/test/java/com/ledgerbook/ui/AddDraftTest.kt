package com.ledgerbook.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.ledgerbook.AppRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class AddDraftTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun unfinishedAmountSurvivesNavigationUntilSaved() {
        compose.setContent { AppRoot() }
        fun tap(label: String) {
            compose.onNodeWithText(label).performClick()
        }
        fun leaveAndReturn() {
            tap("账单")
            compose.waitForIdle()
            tap("＋")
            compose.waitForIdle()
        }
        tap("8")
        tap("7")
        tap(".")
        leaveAndReturn()
        compose.onNodeWithText("87.").assertIsDisplayed()
        tap("6")
        tap("保存")
        leaveAndReturn()
        compose.onNodeWithText("87.6").assertDoesNotExist()
    }
}
