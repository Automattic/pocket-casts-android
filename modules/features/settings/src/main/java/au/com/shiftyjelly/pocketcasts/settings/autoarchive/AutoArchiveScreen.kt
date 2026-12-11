package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import au.com.shiftyjelly.pocketcasts.compose.AppThemeWithBackground
import au.com.shiftyjelly.pocketcasts.compose.bars.ThemedTopAppBar
import au.com.shiftyjelly.pocketcasts.compose.components.HorizontalDivider
import au.com.shiftyjelly.pocketcasts.compose.components.SettingInfoRow
import au.com.shiftyjelly.pocketcasts.compose.components.SettingRow
import au.com.shiftyjelly.pocketcasts.compose.components.SettingRowToggle
import au.com.shiftyjelly.pocketcasts.compose.dialogs.RadioOptionsDialog
import au.com.shiftyjelly.pocketcasts.compose.preview.ThemePreviewParameterProvider
import au.com.shiftyjelly.pocketcasts.compose.theme
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.localization.R as LR

/**
 * Stateless Auto Archive screen. It renders [uiState] and reports every interaction as an [AutoArchiveUiAction] through [onUiAction].
 * The layout, strings and semantics match [au.com.shiftyjelly.pocketcasts.settings.AutoArchiveSettingsPage].
 */
@Composable
internal fun AutoArchiveScreen(
    uiState: AutoArchiveUiState,
    bottomInset: Dp,
    onUiAction: (AutoArchiveUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.theme.colors.primaryUi02),
    ) {
        ThemedTopAppBar(
            title = stringResource(LR.string.settings_title_auto_archive),
            onNavigationClick = { onUiAction(AutoArchiveUiAction.BackClicked) },
        )

        LazyColumn(
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(bottom = bottomInset),
        ) {
            item {
                SettingRow(
                    primaryText = stringResource(LR.string.settings_archive_played),
                    secondaryText = stringResource(uiState.archiveAfterPlayingLabel),
                    toggle = SettingRowToggle.None,
                    modifier = Modifier.clickable { onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingClicked) },
                )
            }

            item {
                SettingRow(
                    primaryText = stringResource(LR.string.settings_auto_archive_inactive),
                    secondaryText = stringResource(uiState.archiveInactiveLabel),
                    toggle = SettingRowToggle.None,
                    modifier = Modifier.clickable { onUiAction(AutoArchiveUiAction.ArchiveInactiveClicked) },
                )
            }

            item {
                SettingInfoRow(
                    text = stringResource(LR.string.settings_auto_archive_time_limits),
                )
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }

            item {
                SettingRow(
                    primaryText = stringResource(LR.string.settings_auto_archive_starred),
                    secondaryText = stringResource(uiState.starredSummary),
                    toggle = SettingRowToggle.Switch(checked = uiState.starredEpisodes),
                    modifier = Modifier.toggleable(
                        value = uiState.starredEpisodes,
                        role = Role.Switch,
                        onValueChange = { onUiAction(AutoArchiveUiAction.StarredChanged(it)) },
                    ),
                )
            }
        }

        when (val dialog = uiState.dialog) {
            is AutoArchiveDialogUiState.ArchiveAfterPlaying -> {
                RadioOptionsDialog(
                    title = stringResource(LR.string.podcast_settings_played_episodes),
                    selectedOption = dialog.selected,
                    allOptions = AutoArchiveAfterPlaying.All,
                    optionName = { option -> stringResource(option.stringRes) },
                    onSelectOption = { onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingSelected(it)) },
                    onDismiss = { onUiAction(AutoArchiveUiAction.DialogDismissed) },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }

            is AutoArchiveDialogUiState.ArchiveInactive -> {
                RadioOptionsDialog(
                    title = stringResource(LR.string.settings_inactive_episodes),
                    selectedOption = dialog.selected,
                    allOptions = AutoArchiveInactive.All,
                    optionName = { option -> stringResource(option.stringRes) },
                    onSelectOption = { onUiAction(AutoArchiveUiAction.ArchiveInactiveSelected(it)) },
                    onDismiss = { onUiAction(AutoArchiveUiAction.DialogDismissed) },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }

            null -> Unit
        }
    }
}

private val previewState = AutoArchiveUiStateMapper.map(
    AutoArchiveState(
        starredEpisodes = true,
        archiveAfterPlaying = AutoArchiveAfterPlaying.AfterPlaying,
        archiveInactive = AutoArchiveInactive.Days30,
    ),
)

@Preview
@Composable
private fun AutoArchiveScreenPreview(
    @PreviewParameter(ThemePreviewParameterProvider::class) themeType: Theme.ThemeType,
) {
    AppThemeWithBackground(themeType) {
        AutoArchiveScreen(
            uiState = previewState,
            bottomInset = 0.dp,
            onUiAction = {},
        )
    }
}

@Preview
@Composable
private fun AutoArchiveScreenArchiveAfterPlayingDialogPreview() {
    AppThemeWithBackground(Theme.ThemeType.LIGHT) {
        AutoArchiveScreen(
            uiState = previewState.copy(dialog = AutoArchiveDialogUiState.ArchiveAfterPlaying(selected = AutoArchiveAfterPlaying.AfterPlaying)),
            bottomInset = 0.dp,
            onUiAction = {},
        )
    }
}

@Preview
@Composable
private fun AutoArchiveScreenArchiveInactiveDialogPreview() {
    AppThemeWithBackground(Theme.ThemeType.DARK) {
        AutoArchiveScreen(
            uiState = previewState.copy(
                starredEpisodes = false,
                starredSummary = LR.string.settings_auto_archive_no_starred_summary,
                dialog = AutoArchiveDialogUiState.ArchiveInactive(selected = AutoArchiveInactive.Days30),
            ),
            bottomInset = 0.dp,
            onUiAction = {},
        )
    }
}
