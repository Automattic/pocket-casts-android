package au.com.shiftyjelly.pocketcasts.referrals

import android.graphics.Color
import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import au.com.shiftyjelly.pocketcasts.compose.adaptive.isAtMostMediumHeight
import au.com.shiftyjelly.pocketcasts.compose.adaptive.isAtMostMediumWidth
import au.com.shiftyjelly.pocketcasts.compose.extensions.contentWithoutConsumedInsets
import au.com.shiftyjelly.pocketcasts.ui.helper.FragmentHostListener
import au.com.shiftyjelly.pocketcasts.ui.helper.NavigationBarColor
import au.com.shiftyjelly.pocketcasts.ui.helper.StatusBarIconColor
import au.com.shiftyjelly.pocketcasts.utils.extensions.requireParcelable
import au.com.shiftyjelly.pocketcasts.views.fragments.BaseFragment
import au.com.shiftyjelly.pocketcasts.views.helper.UiUtil.setBackgroundColor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import androidx.compose.ui.graphics.Color as ComposeColor

@AndroidEntryPoint
class ReferralsGuestPassFragment : BaseFragment() {
    private val args get() = requireArguments().requireParcelable<Args>(NEW_INSTANCE_ARG)
    private val pageType get() = args.pageType

    override var statusBarIconColor: StatusBarIconColor = StatusBarIconColor.Light

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ) = contentWithoutConsumedInsets {
        val windowSize = currentWindowAdaptiveInfoV2().windowSizeClass

        setBackgroundColor(view, ComposeColor.Transparent.toArgb())

        val onDismiss: () -> Unit = {
            (activity as? FragmentHostListener)?.closeBottomSheet()
        }

        when (pageType) {
            ReferralsPageType.Send -> {
                ReferralsSendGuestPassPage(
                    onDismiss = { onDismiss() },
                )
            }

            ReferralsPageType.Claim -> ReferralsClaimGuestPassPage(
                onDismiss = { onDismiss() },
            )

            ReferralsPageType.InvalidOffer -> ReferralsInvalidOfferPage(
                onDismiss = { onDismiss() },
            )
        }

        LaunchedEffect(Unit) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    if (windowSize.isAtMostMediumWidth() || windowSize.isAtMostMediumHeight()) {
                        delay(200) // To prevent race condition in updating activity's status bar color from tab fragments on fresh install
                        updateStatusAndNavColors()
                    }
                }
            }
        }
    }.apply {
        consumeWindowInsets = false
    }

    private fun updateStatusAndNavColors() {
        activity?.let {
            theme.updateWindowNavigationBarColor(window = it.window, navigationBarColor = NavigationBarColor.Color(color = Color.BLACK, lightIcons = true))
            theme.updateWindowStatusBarIcons(window = it.window, statusBarIconColor = StatusBarIconColor.Light)
        }
    }

    @Parcelize
    private class Args(
        val pageType: ReferralsPageType,
    ) : Parcelable

    companion object {
        private const val NEW_INSTANCE_ARG = "ReferralsGuestPassFragment"
        fun newInstance(pageType: ReferralsPageType) = ReferralsGuestPassFragment().apply {
            arguments = Bundle().apply {
                putParcelable(NEW_INSTANCE_ARG, Args(pageType))
            }
        }
    }

    enum class ReferralsPageType {
        Send,
        Claim,
        InvalidOffer,
    }
}
