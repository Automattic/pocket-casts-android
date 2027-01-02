package au.com.shiftyjelly.pocketcasts.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.CURRENT_API
import com.android.tools.lint.detector.api.Issue

/**
 * Pocket Casts' own Android Lint checks. Every Android module runs them, next to the security and WordPress checks.
 */
class PocketCastsIssueRegistry : IssueRegistry() {
    override val issues: List<Issue> = listOf(
        MviReducerPurityDetector.DEPENDENCIES,
        MviReducerPurityDetector.MUTABLE_STATE,
    )

    override val api: Int = CURRENT_API

    override val minApi: Int = CURRENT_API

    override val vendor: Vendor = Vendor(
        vendorName = "Pocket Casts",
        identifier = "pocketcasts-lint-rules",
        feedbackUrl = "https://github.com/Automattic/pocket-casts-android/issues",
    )
}
