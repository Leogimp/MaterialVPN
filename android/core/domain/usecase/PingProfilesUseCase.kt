package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.PingMeasurement
import com.materialvpn.core.domain.repository.PingOutcome
import com.materialvpn.core.domain.repository.ProfilePinger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class PingProfilesUseCase(
    private val pinger: ProfilePinger,
    private val configRepository: ConfigRepository,
) {
    suspend fun invoke(profiles: List<StoredProfile>): Map<ProfileId, PingMeasurement> = coroutineScope {
        val uniqueProfiles = profiles.distinctBy(StoredProfile::id)
        if (uniqueProfiles.isEmpty()) return@coroutineScope emptyMap()

        val concurrencyLimit = Semaphore(MAX_CONCURRENT_PROBES)
        val measurements =
            uniqueProfiles
                .map { storedProfile ->
                    async(Dispatchers.IO) {
                        concurrencyLimit.withPermit {
                            try {
                                pinger.measure(storedProfile.profile).normalized()
                            } catch (cancelled: CancellationException) {
                                // A probe may cancel itself. Preserve that result unless the caller's job is cancelled.
                                currentCoroutineContext().ensureActive()
                                PingMeasurement(latencyMs = null, outcome = PingOutcome.CANCELLED)
                            }
                        }
                    }
                }.awaitAll()

        val results = uniqueProfiles.zip(measurements)
        configRepository.updateLatencies(
            results.associate { (storedProfile, measurement) -> storedProfile.id to measurement.latencyMs },
        )
        results.associate { (storedProfile, measurement) -> storedProfile.id to measurement }
    }

    private fun PingMeasurement.normalized(): PingMeasurement =
        when {
            outcome == PingOutcome.SUCCESS && latencyMs != null && latencyMs >= 0 -> this
            outcome == PingOutcome.SUCCESS -> PingMeasurement(null, PingOutcome.UNREACHABLE)
            else -> copy(latencyMs = null)
        }

    private companion object {
        const val MAX_CONCURRENT_PROBES = 8
    }
}
