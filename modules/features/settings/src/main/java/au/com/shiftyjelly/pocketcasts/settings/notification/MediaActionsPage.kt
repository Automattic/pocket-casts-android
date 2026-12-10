package au.com.shiftyjelly.pocketcasts.settings.notification

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.compose.bars.ThemedTopAppBar
import au.com.shiftyjelly.pocketcasts.compose.components.SettingRow
import au.com.shiftyjelly.pocketcasts.compose.components.SettingRowToggle
import au.com.shiftyjelly.pocketcasts.compose.preview.ThemePreviewParameterProvider
import au.com.shiftyjelly.pocketcasts.compose.rearrange.MenuAction
import au.com.shiftyjelly.pocketcasts.compose.rearrange.MenuActionRearrange
import au.com.shiftyjelly.pocketcasts.compose.theme
import au.com.shiftyjelly.pocketcasts.images.R
import au.com.shiftyjelly.pocketcasts.settings.notification.MediaActionsViewModel.State
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
fun MediaActionsPage(
    bottomInset: Dp,
    state: State,
    onBackPress: () -> Unit,
    onShowCustomActionsChange: (Boolean) -> Unit,
    onNextPreviousTrackSkipButtonsChange: (Boolean) -> Unit,
    onActionsOrderChange: (List<MenuAction>) -> Unit,
    modifier: Modifier = Modifier,
    onActionMove: (fromIndex: Int, toIndex: Int, action: MenuAction) -> Unit = { _, _, _ -> },
) {
    Column(modifier = modifier.background(MaterialTheme.theme.colors.primaryUi02)) {
        ThemedTopAppBar(
            title = stringResource(LR.string.settings_media_actions_customise),
            onNavigationClick = onBackPress,
        )

        MenuActionRearrange(
            header = {
                PageHeader(
                    customActionsVisibility = state.customActionsVisibility,
                    isBookmarkEnabled = state.isBookmarkEnabled,
                    chooseCount = state.chooseCount,
                    onShowCustomActionsChange = onShowCustomActionsChange,
                    nextPreviousTrackSkipButtons = state.nextPreviousTrackSkipButtons,
                    onNextPreviousTrackSkipButtonsChange = onNextPreviousTrackSkipButtonsChange,
                )
            },
            menuActions = state.actions,
            onChangeOrder = onActionsOrderChange,
            onMoveAction = onActionMove,
            chooseCount = state.chooseCount,
            enabled = state.customActionsVisibility,
            otherActionsTitle = stringResource(LR.string.settings_other_media_actions),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomInset + 8.dp),
        )
    }
}

@Composable
private fun PageHeader(
    customActionsVisibility: Boolean,
    isBookmarkEnabled: Boolean,
    chooseCount: Int,
    nextPreviousTrackSkipButtons: Boolean,
    onShowCustomActionsChange: (Boolean) -> Unit,
    onNextPreviousTrackSkipButtonsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        ShowCustomActionsSettings(
            customActionsVisibility = customActionsVisibility,
            isBookmarkEnabled = isBookmarkEnabled,
            onShowCustomActionsChange = onShowCustomActionsChange,
        )
        PixelWatchSKipButtonsSetting(
            nextPreviousTrackSkipButtons = nextPreviousTrackSkipButtons,
            onNextPreviousTrackSkipButtonsChange = onNextPreviousTrackSkipButtonsChange,
        )
        Spacer(Modifier.height(16.dp))
        SettingRow(
            primaryText = stringResource(LR.string.settings_media_actions_prioritize_title),
            secondaryText = if (isBookmarkEnabled) {
                stringResource(LR.string.settings_media_actions_prioritize_subtitle_top_count, chooseCount)
            } else {
                stringResource(LR.string.settings_media_actions_prioritize_subtitle)
            },
            indent = false,
            modifier = Modifier
                .then(if (customActionsVisibility) Modifier else Modifier.alpha(0.4f))
                .semantics(mergeDescendants = true) {},
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ShowCustomActionsSettings(
    customActionsVisibility: Boolean,
    isBookmarkEnabled: Boolean,
    onShowCustomActionsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingRow(
        primaryText = stringResource(LR.string.settings_media_actions_show_title),
        secondaryText = stringResource(
            if (isBookmarkEnabled) LR.string.settings_media_actions_show_subtitle_automotive else LR.string.settings_media_actions_show_subtitle,
        ),
        toggle = SettingRowToggle.Switch(checked = customActionsVisibility),
        indent = false,
        modifier = modifier
            .padding(top = 8.dp)
            .toggleable(
                value = customActionsVisibility,
                role = Role.Switch,
            ) {
                onShowCustomActionsChange(it)
            },
    )
}

@Composable
private fun PixelWatchSKipButtonsSetting(
    nextPreviousTrackSkipButtons: Boolean,
    onNextPreviousTrackSkipButtonsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingRow(
        primaryText = stringResource(LR.string.settings_pixel_watch_title),
        secondaryText = stringResource(LR.string.settings_pixel_watch_subtitle),
        toggle = SettingRowToggle.Switch(checked = nextPreviousTrackSkipButtons),
        indent = false,
        modifier = modifier
            .padding(top = 8.dp)
            .toggleable(
                value = nextPreviousTrackSkipButtons,
                role = Role.Switch,
            ) {
                onNextPreviousTrackSkipButtonsChange(it)
            },
    )
}

@Preview
@Composable
private fun MediaActionsPagePreview(@PreviewParameter(ThemePreviewParameterProvider::class) themeType: Theme.ThemeType) {
    AppTheme(themeType) {
        MediaActionsPage(
            bottomInset = 0.dp,
            state = State(
                actions = listOf(
                    MenuAction("1", LR.string.playback_speed, R.drawable.ic_speed_number),
                    MenuAction("2", LR.string.star, R.drawable.ic_star),
                    MenuAction("3", LR.string.mark_as_played, R.drawable.ic_markasplayed),
                    MenuAction("4", LR.string.add_bookmark, R.drawable.ic_bookmark, showPlusBadge = true),
                    MenuAction("5", LR.string.play_next, R.drawable.ic_skip_next),
                    MenuAction("6", LR.string.archive, R.drawable.ic_archive),
                ),
                customActionsVisibility = true,
                chooseCount = 4,
                isBookmarkEnabled = true,
            ),
            onBackPress = {},
            onShowCustomActionsChange = {},
            onNextPreviousTrackSkipButtonsChange = {},
            onActionsOrderChange = {},
        )
    }
}
