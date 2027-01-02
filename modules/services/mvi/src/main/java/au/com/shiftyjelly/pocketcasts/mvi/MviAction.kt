package au.com.shiftyjelly.pocketcasts.mvi

/**
 * An event that can change a screen's state. The reducer is the only place actions turn into state and effects.
 *
 * Define one sealed hierarchy per screen. Actions that come from the UI implement [MviUiAction]. Other actions, such
 * as the result of asynchronous work, implement only [MviAction] and are sent with [MviViewModel.onInternalAction].
 */
interface MviAction

/**
 * An action that comes from the UI: a click, a selection, a screen being shown. The UI sends these to
 * [MviViewModel.onUiAction].
 */
interface MviUiAction : MviAction
