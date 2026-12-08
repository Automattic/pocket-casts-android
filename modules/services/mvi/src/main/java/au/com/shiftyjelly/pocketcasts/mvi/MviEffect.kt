package au.com.shiftyjelly.pocketcasts.mvi

/**
 * A side effect requested by the reducer: something that happens because of an action but is not state, such as
 * saving a setting, sending analytics or navigating.
 *
 * Define one sealed hierarchy per screen. Effects the ViewModel runs itself implement only [MviEffect] and go to
 * [MviViewModel.handleInternalEffect]. Effects the UI must handle implement [MviUiEffect].
 */
interface MviEffect

/**
 * A one-shot effect for the UI, such as navigating back or showing a snackbar. It is delivered once, through
 * [MviViewModel.uiEffects], and never replayed.
 */
interface MviUiEffect : MviEffect

/**
 * Use in the `else` branch of [MviViewModel.handleInternalEffect]: UI effects never reach it.
 */
fun uiEffectInInternalLayerError(effect: MviEffect): Nothing = error("UI effect in the internal layer: $effect")

/**
 * Use in the `else` branch of the UI effect handler (`HandleUiEffects {}`): internal effects never reach it.
 */
fun internalEffectInUiLayerError(effect: MviEffect): Nothing = error("Internal effect in the UI layer: $effect")
