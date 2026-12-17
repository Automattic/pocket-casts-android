package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@RunWith(RobolectricTestRunner::class)
class AutoArchiveScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val actions = mutableListOf<AutoArchiveUiAction>()

    private val defaultState = AutoArchiveUiState(
        archiveAfterPlayingLabel = AutoArchiveAfterPlaying.AfterPlaying.stringRes,
        archiveInactiveLabel = AutoArchiveInactive.Days30.stringRes,
        starredEpisodes = true,
        starredSummary = LR.string.settings_auto_archive_starred_summary,
        dialog = null,
    )

    @Test
    fun `shows title, rows and selected values`() {
        setContent(defaultState)

        composeTestRule.onNodeWithText(string(LR.string.settings_title_auto_archive)).assertExists()
        composeTestRule.onNodeWithText(string(LR.string.settings_archive_played)).assertExists()
        composeTestRule.onNodeWithText(string(AutoArchiveAfterPlaying.AfterPlaying.stringRes)).assertExists()
        composeTestRule.onNodeWithText(string(LR.string.settings_auto_archive_inactive)).assertExists()
        composeTestRule.onNodeWithText(string(AutoArchiveInactive.Days30.stringRes)).assertExists()
        composeTestRule.onNodeWithText(string(LR.string.settings_auto_archive_starred)).assertExists()
        composeTestRule.onNodeWithText(string(LR.string.settings_auto_archive_starred_summary)).assertExists()
    }

    @Test
    fun `starred row is an on switch when starred episodes are included`() {
        setContent(defaultState)

        composeTestRule.onNode(starredSwitch()).assertIsOn()
    }

    @Test
    fun `starred row is an off switch with the no starred summary`() {
        setContent(
            defaultState.copy(starredEpisodes = false, starredSummary = LR.string.settings_auto_archive_no_starred_summary),
        )

        composeTestRule.onNode(starredSwitch()).assertIsOff()
        composeTestRule.onNodeWithText(string(LR.string.settings_auto_archive_no_starred_summary)).assertExists()
    }

    @Test
    fun `toggling starred sends the new value`() {
        setContent(defaultState)

        composeTestRule.onNode(starredSwitch()).performClick()

        assertEquals(listOf(AutoArchiveUiAction.StarredChanged(enabled = false)), actions)
    }

    @Test
    fun `row clicks send dialog actions`() {
        setContent(defaultState)

        composeTestRule.onNodeWithText(string(LR.string.settings_archive_played)).performClick()
        composeTestRule.onNodeWithText(string(LR.string.settings_auto_archive_inactive)).performClick()

        assertEquals(
            listOf(AutoArchiveUiAction.ArchiveAfterPlayingClicked, AutoArchiveUiAction.ArchiveInactiveClicked),
            actions,
        )
    }

    @Test
    fun `no dialog is shown by default`() {
        setContent(defaultState)

        composeTestRule.onNodeWithText(string(LR.string.podcast_settings_played_episodes)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(LR.string.settings_inactive_episodes)).assertDoesNotExist()
    }

    @Test
    fun `archive after playing dialog lists options and sends the selection`() {
        setContent(defaultState.copy(dialog = AutoArchiveDialogUiState.ArchiveAfterPlaying(selected = AutoArchiveAfterPlaying.AfterPlaying)))

        composeTestRule.onNodeWithText(string(LR.string.podcast_settings_played_episodes)).assertExists()
        // The selected value also shows in the row behind the dialog.
        AutoArchiveAfterPlaying.All.forEach { option ->
            val expectedCount = if (option == AutoArchiveAfterPlaying.AfterPlaying) 2 else 1
            composeTestRule.onAllNodesWithText(string(option.stringRes)).assertCountEquals(expectedCount)
        }

        composeTestRule.onNodeWithText(string(AutoArchiveAfterPlaying.Weeks1.stringRes)).performClick()

        assertEquals(listOf(AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Weeks1)), actions)
    }

    @Test
    fun `archive inactive dialog lists options and sends the selection`() {
        setContent(defaultState.copy(dialog = AutoArchiveDialogUiState.ArchiveInactive(selected = AutoArchiveInactive.Days30)))

        composeTestRule.onNodeWithText(string(LR.string.settings_inactive_episodes)).assertExists()
        // The selected value also shows in the row behind the dialog.
        AutoArchiveInactive.All.forEach { option ->
            val expectedCount = if (option == AutoArchiveInactive.Days30) 2 else 1
            composeTestRule.onAllNodesWithText(string(option.stringRes)).assertCountEquals(expectedCount)
        }

        composeTestRule.onNodeWithText(string(AutoArchiveInactive.Days90.stringRes)).performClick()

        assertEquals(listOf(AutoArchiveUiAction.ArchiveInactiveSelected(AutoArchiveInactive.Days90)), actions)
    }

    @Test
    fun `toolbar back sends back action`() {
        setContent(defaultState)

        composeTestRule.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(AutoArchiveUiAction.BackClicked), actions)
    }

    @Test
    fun `system back with a dialog open dismisses the dialog`() {
        var state by mutableStateOf(
            AutoArchiveState(
                starredEpisodes = true,
                archiveAfterPlaying = AutoArchiveAfterPlaying.AfterPlaying,
                archiveInactive = AutoArchiveInactive.Days30,
                openDialog = AutoArchiveDialog.ArchiveInactive,
            ),
        )
        composeTestRule.setContent {
            AppTheme(Theme.ThemeType.LIGHT) {
                AutoArchiveScreen(
                    uiState = AutoArchiveUiStateMapper.map(state),
                    bottomInset = 0.dp,
                    onUiAction = { action ->
                        actions += action
                        state = AutoArchiveReducer.reduce(state, action).state
                    },
                )
            }
        }

        // Press system back on the dialog window, as a user would.
        composeTestRule.runOnUiThread {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertEquals(listOf(AutoArchiveUiAction.DialogDismissed), actions)
        composeTestRule.onNodeWithText(string(LR.string.settings_inactive_episodes)).assertDoesNotExist()
    }

    private fun setContent(state: AutoArchiveUiState) {
        composeTestRule.setContent {
            AppTheme(Theme.ThemeType.LIGHT) {
                AutoArchiveScreen(
                    uiState = state,
                    bottomInset = 0.dp,
                    onUiAction = { actions += it },
                )
            }
        }
    }

    private fun starredSwitch() = isToggleable() and
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    private fun string(id: Int) = context.getString(id)
}
