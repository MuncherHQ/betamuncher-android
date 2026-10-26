package com.betamuncher.app

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.ui.component.AddToWishlistDialog
import com.betamuncher.app.ui.component.BetaStatusChip
import com.betamuncher.app.ui.theme.BetaMuncherTheme
import com.betamuncher.core.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoreComposableTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun betaStatusChip_displaysStatusLabels() {
        composeRule.setContent {
            BetaMuncherTheme {
                Column {
                    BetaStatusChip(status = BetaStatus.OPEN)
                    BetaStatusChip(status = BetaStatus.ENROLLED)
                    BetaStatusChip(status = BetaStatus.FULL)
                    BetaStatusChip(status = BetaStatus.NONE)
                }
            }
        }

        composeRule.onNodeWithText(targetContext.getString(R.string.status_open)).assertIsDisplayed()
        composeRule.onNodeWithText(targetContext.getString(R.string.status_enrolled)).assertIsDisplayed()
        composeRule.onNodeWithText(targetContext.getString(R.string.status_full)).assertIsDisplayed()
        composeRule.onNodeWithText(targetContext.getString(R.string.status_none)).assertIsDisplayed()
    }

    @Test
    fun addToWishlistDialog_validatesPackageNameBeforeAdding() {
        var addedPackageName: String? = null
        composeRule.setContent {
            BetaMuncherTheme {
                AddToWishlistDialog(
                    onDismiss = {},
                    onAdd = { addedPackageName = it },
                )
            }
        }

        composeRule.onNodeWithText(targetContext.getString(R.string.wishlist_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText(targetContext.getString(R.string.action_add)).assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextInput("not a package")

        composeRule.onNodeWithText(targetContext.getString(R.string.wishlist_dialog_error)).assertIsDisplayed()
        composeRule.onNodeWithText(targetContext.getString(R.string.action_add)).assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput("Com.Example.App")
        composeRule.onNodeWithText(targetContext.getString(R.string.action_add)).assertIsEnabled().performClick()

        // Package names are case-sensitive: the dialog must save exactly what was typed.
        composeRule.runOnIdle {
            assertEquals("Com.Example.App", addedPackageName)
        }
    }
}
