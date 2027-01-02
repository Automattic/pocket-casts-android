package au.com.shiftyjelly.pocketcasts.wear.ui.settings

import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.wear.compose.navigation.composable
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.AUTHENTICATION_SUB_GRAPH
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ObtainConfirmationScreen
import au.com.shiftyjelly.pocketcasts.localization.R as LR

fun NavGraphBuilder.settingsRoutes(navController: NavController) {
    settingsUrlScreens()

    composable(
        route = SettingsScreen.ROUTE,
    ) {
        SettingsScreen(
            signInClick = { navController.navigate(AUTHENTICATION_SUB_GRAPH) },
            navigateToLogOutConfirmation = { navController.navigate(SettingsScreen.LOG_OUT_CONFIRMATION_ROUTE) },
            navigateToPrivacySettings = { navController.navigate(PrivacySettingsScreen.ROUTE) },
            navigateToAbout = { navController.navigate(WearAboutScreen.ROUTE) },
            navigateToHelp = { navController.navigate(HelpScreen.ROUTE) },
        )
    }

    composable(
        route = SettingsScreen.LOG_OUT_CONFIRMATION_ROUTE,
    ) {
        val viewModel = hiltViewModel<SettingsViewModel>()

        ObtainConfirmationScreen(
            text = stringResource(LR.string.wear_log_out_confirmation),
            onConfirm = {
                // Nothing is popped when a second tap lands while the screen is closing.
                val isFirstTap = navController.popBackStack(SettingsScreen.ROUTE, inclusive = false)
                if (isFirstTap) {
                    viewModel.signOutAndClearData()
                }
            },
            onCancel = { navController.popBackStack(SettingsScreen.ROUTE, inclusive = false) },
        )
    }

    composable(
        route = PrivacySettingsScreen.ROUTE,
    ) {
        PrivacySettingsScreen()
    }

    composable(
        route = WearAboutScreen.ROUTE,
    ) {
        WearAboutScreen(
            onTermsOfServiceClick = { navController.navigate(UrlScreenRoutes.TERMS_OF_SERVICES) },
            onPrivacyClick = { navController.navigate(UrlScreenRoutes.PRIVACY) },
        )
    }

    composable(
        route = HelpScreen.ROUTE,
    ) {
        HelpScreen()
    }
}
