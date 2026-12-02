package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.PingMeasurement
import com.materialvpn.core.domain.repository.PingOutcome
import com.materialvpn.core.domain.testing.RecordingConfigRepository
import com.materialvpn.core.domain.testing.RecordingProfilePinger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PingProfilesUseCaseTest {
    @Test
    fun emptyInputDoesNotProbeOrPersist() =
        runBlocking {
            val pinger = RecordingProfilePinger { PingMeasurement(1, PingOutcome.SUCCESS) }
            val repository = repository()
            assertTrue(PingProfilesUseCase(pinger, repository).invoke(emptyList()).isEmpty())
            assertTrue(pinger.measuredProfiles.isEmpty())
            assertTrue(repository.latencyBatches.isEmpty())
        }

    @Test
    fun persistsOneNormalizedBatchAndReturnsResultsInInputOrder() =
        runBlocking {
            val profiles = storedProfiles(3)
            val pinger =
                RecordingProfilePinger { profile ->
                    when (profile.name) {
                        "0" -> PingMeasurement(12, PingOutcome.SUCCESS)
                        "1" -> PingMeasurement(99, PingOutcome.TIMEOUT)
                        else -> PingMeasurement(null, PingOutcome.SUCCESS)
                    }
                }
            val repository = repository()
            val results = PingProfilesUseCase(pinger, repository).invoke(profiles)
            assertEquals(PingMeasurement(12, PingOutcome.SUCCESS), results[profiles[0].id])
            assertEquals(PingMeasurement(null, PingOutcome.TIMEOUT), results[profiles[1].id])
            assertEquals(PingMeasurement(null, PingOutcome.UNREACHABLE), results[profiles[2].id])
            assertEquals(
                listOf(profiles[0].id to 12, profiles[1].id to null, profiles[2].id to null),
                repository.latencyBatches.single().toList(),
            )
        }

    @Test
    fun duplicateProfileIdsAreProbedOnce() =
        runBlocking {
            val profile = storedProfiles(1).single()
            val pinger = RecordingProfilePinger { PingMeasurement(1, PingOutcome.SUCCESS) }
            PingProfilesUseCase(pinger, repository()).invoke(listOf(profile, profile))
            assertEquals(1, pinger.measuredProfiles.size)
        }

    @Test
    fun concurrencyNeverExceedsEight() =
        runBlocking {
            val active = AtomicInteger()
            val maximum = AtomicInteger()
            val pinger =
                RecordingProfilePinger {
                    val current = active.incrementAndGet()
                    maximum.accumulateAndGet(current, ::maxOf)
                    try {
                        delay(25)
                        PingMeasurement(1, PingOutcome.SUCCESS)
                    } finally {
                        active.decrementAndGet()
                    }
                }
            val results = PingProfilesUseCase(pinger, repository()).invoke(storedProfiles(24))
            assertEquals(24, results.size)
            assertTrue("Maximum concurrency was ${maximum.get()}", maximum.get() <= 8)
            assertEquals(0, active.get())
        }

    @Test
    fun probeCancellationIsReturnedAsPartialResultWhenCallerIsStillActive() =
        runBlocking {
            val profiles = storedProfiles(3)
            val pinger =
                RecordingProfilePinger { profile ->
                    if (profile.name == "1") throw kotlinx.coroutines.CancellationException("probe cancelled")
                    PingMeasurement(2, PingOutcome.SUCCESS)
                }
            val repository = repository()
            val results = PingProfilesUseCase(pinger, repository).invoke(profiles)
            assertEquals(3, results.size)
            assertEquals(PingMeasurement(null, PingOutcome.CANCELLED), results[profiles[1].id])
            assertEquals(1, repository.latencyBatches.size)
        }

    @Test
    fun callerCancellationPropagatesAndDoesNotPersistPartialBatch() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val pinger =
                RecordingProfilePinger {
                    started.complete(Unit)
                    awaitCancellation()
                }
            val repository = repository()
            val job = async { PingProfilesUseCase(pinger, repository).invoke(storedProfiles(1)) }
            withTimeout(2_000) { started.await() }
            job.cancel()
            job.join()
            assertTrue(job.isCancelled)
            assertTrue(repository.latencyBatches.isEmpty())
        }

    private fun repository() =
        RecordingConfigRepository(MutableStateFlow<ConfigDataState>(ConfigDataState.Ready(ConfigLibrary())))

    private fun storedProfiles(count: Int): List<StoredProfile> =
        List(count) { index ->
            StoredProfile(
                id = ProfileId(index.toString()),
                groupId = ConfigGroupId("group"),
                profile = VlessProfile(name = index.toString()),
            )
        }
}
