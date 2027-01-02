package au.com.shiftyjelly.pocketcasts.wear.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ObtainConfirmationScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.StreamingConfirmationScreen.Result
import com.google.android.horologist.compose.layout.ScreenScaffold
import au.com.shiftyjelly.pocketcasts.localization.R as LR

object StreamingConfirmationScreen {
    const val RESULT_KEY_ARGUMENT = "resultKey"
    const val ROUTE = "streaming_confirmation/{$RESULT_KEY_ARGUMENT}"

    // The episode and Now Playing pages share a back stack entry, so each needs its own key.
    const val EPISODE_RESULT_KEY = "episode_streaming_confirmation_result"
    const val NOW_PLAYING_RESULT_KEY = "now_playing_streaming_confirmation_result"

    fun navigateRoute(resultKey: String) = "streaming_confirmation/$resultKey"

    enum class Result {
        CONFIRMED,
        CANCELLED,
    }
}

@Composable
fun StreamingConfirmationScreen(
    onFinish: (Result) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenScaffold(
        timeText = {},
        modifier = modifier,
    ) {
        ObtainConfirmationScreen(
            text = stringResource(LR.string.stream_warning_summary_short),
            onConfirm = { onFinish(Result.CONFIRMED) },
            onCancel = { onFinish(Result.CANCELLED) },
        )
    }
}
