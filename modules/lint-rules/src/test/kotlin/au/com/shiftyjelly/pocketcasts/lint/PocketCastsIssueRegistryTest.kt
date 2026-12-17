package au.com.shiftyjelly.pocketcasts.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.LintClient
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PocketCastsIssueRegistryTest {
    @Before
    fun setUp() {
        // Lint refuses to create a registry until it knows which client is running it.
        LintClient.clientName = LintClient.CLIENT_UNIT_TESTS
    }

    @Test
    fun `lint finds the registry through its service file`() {
        val registries = ServiceLoader.load(IssueRegistry::class.java).toList()

        assertTrue(registries.any { registry -> registry is PocketCastsIssueRegistry })
    }

    @Test
    fun `registry lists every MVI reducer issue`() {
        assertEquals(
            listOf(MviReducerPurityDetector.DEPENDENCIES, MviReducerPurityDetector.MUTABLE_STATE),
            PocketCastsIssueRegistry().issues,
        )
    }

    @Test
    fun `registry names Pocket Casts as the vendor`() {
        assertEquals("pocketcasts-lint-rules", PocketCastsIssueRegistry().vendor.identifier)
    }
}
