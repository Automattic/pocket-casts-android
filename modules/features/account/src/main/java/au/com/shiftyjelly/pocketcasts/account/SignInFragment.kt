package au.com.shiftyjelly.pocketcasts.account

import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import au.com.shiftyjelly.pocketcasts.account.viewmodel.SignInError
import au.com.shiftyjelly.pocketcasts.account.viewmodel.SignInState
import au.com.shiftyjelly.pocketcasts.account.viewmodel.SignInViewModel
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.compose.extensions.contentWithoutConsumedInsets
import au.com.shiftyjelly.pocketcasts.utils.Util
import au.com.shiftyjelly.pocketcasts.views.fragments.BaseFragment
import au.com.shiftyjelly.pocketcasts.views.helper.UiUtil
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class SignInFragment : BaseFragment() {

    private val viewModel: SignInViewModel by viewModels()
    private var form by mutableStateOf(SignInForm())

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = contentWithoutConsumedInsets {
        AppTheme(theme.activeTheme) {
            val isCar = Util.isCarUiMode(requireContext())
            val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            val form = form
            var email by rememberSaveable { mutableStateOf("") }
            var password by rememberSaveable { mutableStateOf("") }
            LaunchedEffect(Unit) {
                if (email.isNotEmpty()) viewModel.updateEmail(email)
                if (password.isNotEmpty()) viewModel.updatePassword(password)
            }
            SignInPage(
                state = SignInPageState(
                    isCar = isCar,
                    isLandscape = isLandscape,
                    email = email,
                    password = password,
                    isEmailValid = !form.isEmailInvalid,
                    isFormValid = !form.isEmailInvalid && !form.isPasswordInvalid,
                    isLoading = form.isLoading,
                    isProgressVisible = form.isProgressVisible,
                    errorText = form.errorText,
                ),
                onEmailChange = {
                    email = it
                    viewModel.updateEmail(it)
                },
                onPasswordChange = {
                    password = it
                    viewModel.updatePassword(it)
                },
                onSignInClick = ::signIn,
                onForgotPasswordClick = { findNavController().navigate(R.id.action_signInFragment_to_resetPasswordFragment) },
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        form = SignInForm()

        viewModel.clearValues()

        viewModel.signInState.observe(viewLifecycleOwner) { state: SignInState ->
            when (state) {
                is SignInState.Empty -> {
                    updateForm(invalidEmail = false, invalidPwd = false, loading = false)
                }

                is SignInState.Failure -> {
                    form = form.copy(isProgressVisible = false)

                    val invalidEmail = state.errors.contains(SignInError.INVALID_EMAIL)
                    val invalidPwd = state.errors.contains(SignInError.INVALID_PASSWORD)
                    val serverFail = state.errors.contains(SignInError.SERVER)

                    updateForm(invalidEmail, invalidPwd, loading = false)

                    if (serverFail) {
                        val error = state.message ?: "Check your email and password"
                        form = form.copy(errorText = error)
                        viewModel.clearServerError()
                    }
                }

                is SignInState.Loading -> {
                    form = form.copy(errorText = form.errorText?.let { "" }, isProgressVisible = true)

                    updateForm(invalidEmail = false, invalidPwd = false, loading = true)
                }

                is SignInState.Success -> {
                    form = form.copy(isProgressVisible = false)
                    if (findNavController().graph.startDestinationId == R.id.promoCodeFragment) {
                        findNavController().popBackStack(R.id.promoCodeFragment, false)
                    } else {
                        activity?.finish()
                    }
                }
            }
        }
    }

    private fun signIn() {
        val view = view ?: return
        form = form.copy(isProgressVisible = true)
        UiUtil.hideKeyboard(view)
        viewModel.signIn()
    }

    override fun onPause() {
        super.onPause()

        val view = view ?: return
        UiUtil.hideKeyboard(view)
    }

    private fun updateForm(invalidEmail: Boolean, invalidPwd: Boolean, loading: Boolean) {
        form = form.copy(isEmailInvalid = invalidEmail, isPasswordInvalid = invalidPwd, isLoading = loading)
    }
}

private data class SignInForm(
    val isEmailInvalid: Boolean = false,
    val isPasswordInvalid: Boolean = false,
    val isLoading: Boolean = false,
    val isProgressVisible: Boolean = false,
    val errorText: String? = null,
)
