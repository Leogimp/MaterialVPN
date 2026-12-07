package com.materialvpn.core.domain.testing

import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.RefreshSummary
import kotlinx.coroutines.flow.StateFlow

internal class RecordingConfigRepository(
    override val state: StateFlow<ConfigDataState>,
) : ConfigRepository {
    var addManualLinkResult: ConfigMutationResult = ConfigMutationResult.Success(ConfigGroupId("manual"))
    var addSubscriptionResult: ConfigMutationResult = ConfigMutationResult.Success(ConfigGroupId("sub"))
    var refreshSummary = RefreshSummary(total = 0, succeeded = 0, failed = 0, results = emptyList())

    val manualLinks = mutableListOf<String>()
    val subscriptions = mutableListOf<Pair<String, String>>()
    val deletedProfileIds = mutableListOf<ProfileId>()
    val deletedGroupIds = mutableListOf<ConfigGroupId>()
    val selectedGroupIds = mutableListOf<ConfigGroupId>()
    val selectedProfileIds = mutableListOf<ProfileId>()
    val latencyBatches = mutableListOf<Map<ProfileId, Int?>>()
    var refreshCalls = 0
    var deleteGroupResult: Boolean = false

    override suspend fun addManualLink(link: String): ConfigMutationResult {
        manualLinks += link
        return addManualLinkResult
    }

    override suspend fun addSubscription(
        name: String,
        url: String,
    ): ConfigMutationResult {
        subscriptions += name to url
        return addSubscriptionResult
    }

    override suspend fun refreshSubscriptions(): RefreshSummary {
        refreshCalls++
        return refreshSummary
    }

    override suspend fun deleteProfile(profileId: ProfileId): Boolean {
        deletedProfileIds += profileId
        return false
    }

    override suspend fun deleteGroup(groupId: ConfigGroupId): Boolean {
        deletedGroupIds += groupId
        return deleteGroupResult
    }

    override suspend fun selectGroup(groupId: ConfigGroupId) {
        selectedGroupIds += groupId
    }

    override suspend fun selectProfile(profileId: ProfileId) {
        selectedProfileIds += profileId
    }

    override suspend fun updateLatencies(latencies: Map<ProfileId, Int?>) {
        latencyBatches += latencies
    }
}
