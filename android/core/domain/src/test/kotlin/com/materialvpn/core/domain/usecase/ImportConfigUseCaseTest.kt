package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ImportFailure
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.repository.RefreshSummary
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import com.materialvpn.core.domain.repository.SubscriptionRefreshResult
import com.materialvpn.core.domain.testing.RecordingConfigRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportConfigUseCaseTest {
    @Test
    fun profileLinkDelegatesUnchangedAndReturnsRepositoryResult() =
        runBlocking {
            val repository = repository()
            val expected = ConfigMutationResult.Duplicate
            repository.addManualLinkResult = expected
            val result = ImportConfigUseCase(repository).invoke(ImportRequest.ProfileLink(REALITY_LINK))
            assertEquals(expected, result)
            assertEquals(listOf(REALITY_LINK), repository.manualLinks)
            assertTrue(repository.subscriptions.isEmpty())
        }

    @Test
    fun subscriptionUsesDefaultSequentialNameAndDelegatesUrl() =
        runBlocking {
            val repository = repository()
            val url = "https://example.invalid/sub?token=fake"
            ImportConfigUseCase(repository).invoke(ImportRequest.SubscriptionUrl(url))
            assertEquals(listOf("Sub 2" to url), repository.subscriptions)
            assertTrue(repository.manualLinks.isEmpty())
        }

    @Test
    fun invalidRequestsNeverReachRepositoryAndMapToDomainFailure() =
        runBlocking {
            val repository = repository()
            val useCase = ImportConfigUseCase(repository)
            val expected =
                mapOf(
                    ImportFailure.EMPTY_INPUT to ConfigFailure.INVALID_PROFILE_LINK,
                    ImportFailure.UNSUPPORTED_SCHEME to ConfigFailure.INVALID_PROFILE_LINK,
                    ImportFailure.INVALID_PROFILE_LINK to ConfigFailure.INVALID_PROFILE_LINK,
                    ImportFailure.INVALID_SUBSCRIPTION_URL to ConfigFailure.INVALID_SUBSCRIPTION_URL,
                )
            for ((failure, configFailure) in expected) {
                assertEquals(
                    ConfigMutationResult.Failure(configFailure),
                    useCase.invoke(ImportRequest.Invalid(failure)),
                )
            }
            assertTrue(repository.manualLinks.isEmpty())
            assertTrue(repository.subscriptions.isEmpty())
        }

    @Test
    fun refreshUseCaseReturnsRepositorySummaryUnchanged() =
        runBlocking {
            val repository = repository()
            val summary =
                RefreshSummary(
                    total = 1,
                    succeeded = 0,
                    failed = 1,
                    results =
                        listOf(
                            SubscriptionRefreshResult(ConfigGroupId("sub"), false, 0, SubscriptionRefreshError.NETWORK),
                        ),
                )
            repository.refreshSummary = summary
            assertEquals(summary, RefreshSubscriptionsUseCase(repository).invoke())
            assertEquals(1, repository.refreshCalls)
        }

    private fun repository(): RecordingConfigRepository {
        val group = ConfigGroup(ConfigGroupId("sub"), "Sub 1", ConfigGroupType.SUBSCRIPTION)
        val state = MutableStateFlow<ConfigDataState>(ConfigDataState.Ready(ConfigLibrary(groups = listOf(group))))
        return RecordingConfigRepository(state)
    }
}
