package au.com.shiftyjelly.pocketcasts.analytics.experiments

import au.com.shiftyjelly.pocketcasts.analytics.AccountStatusInfo
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import com.automattic.android.experimentation.Experiment
import com.automattic.android.experimentation.VariationsRepository
import com.automattic.android.experimentation.domain.Variation.Control
import com.automattic.android.experimentation.domain.Variation.Treatment
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

class ExperimentProvider @Inject constructor(
    private val repository: VariationsRepository,
    private val accountStatusInfo: AccountStatusInfo,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        const val TAG = "ExperimentsProvider"
        const val PLATFORM = "pocketcasts"
    }

    fun initialize() {
        initialize(accountStatusInfo.getUserIds().id)
    }

    fun initialize(uuid: String) {
        LogBuffer.i(TAG, "Initializing experiments with uuid: $uuid")
        runCatching {
            repository.initialize(anonymousId = uuid, oAuthToken = null)
        }.onFailure { throwable ->
            LogBuffer.e(TAG, throwable, "Failed to initialize experiments")
            runCatching { repository.clear() }.onFailure { Timber.e(it, "Failed to clear experiments") }
        }
    }

    suspend fun refreshExperiments(uuid: String? = null) = withContext(ioDispatcher) {
        clear()
        // This will update the repository with the current user ID
        initialize(uuid ?: accountStatusInfo.getUserIds().id)
    }

    fun getVariation(experiment: ExperimentType): Variation? {
        if (!FeatureFlag.isEnabled(Feature.EXPLAT_EXPERIMENT)) {
            return null
        }

        return runCatching {
            when (val variation = repository.getVariation(Experiment(experiment.identifier))) {
                is Control -> Variation.Control
                is Treatment -> Variation.Treatment(variation.name)
            }
        }.getOrNull()
    }

    private fun clear() {
        LogBuffer.i(TAG, "Clearing experiments")
        repository.clear()
    }
}
