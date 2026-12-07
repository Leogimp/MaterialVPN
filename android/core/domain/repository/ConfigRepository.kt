package com.materialvpn.core.domain.repository

import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import kotlinx.coroutines.flow.StateFlow

enum class DataFailure {
    KEY_INVALIDATED,
    CORRUPT_DATA,
    UNSUPPORTED_SCHEMA,
    IO_ERROR,
}

sealed interface ConfigDataState {
    data object Loading : ConfigDataState

    data class Ready(val library: ConfigLibrary) : ConfigDataState

    data class Failed(val error: DataFailure) : ConfigDataState
}

enum class ConfigFailure {
    INVALID_PROFILE_LINK,
    INVALID_SUBSCRIPTION_URL,
    DUPLICATE,
    STORAGE_FAILURE,
}

sealed interface ConfigMutationResult {
    data class Success(
        val groupId: ConfigGroupId,
        val profileId: ProfileId? = null,
    ) : ConfigMutationResult

    data object Duplicate : ConfigMutationResult

    data class Failure(val error: ConfigFailure) : ConfigMutationResult
}

enum class SubscriptionRefreshError {
    NETWORK,
    HTTP_STATUS,
    BODY_TOO_LARGE,
    PROFILE_LIMIT_EXCEEDED,
    MALFORMED_BODY,
    EMPTY_BODY,
    STORAGE,
}

data class SubscriptionRefreshResult(
    val groupId: ConfigGroupId,
    val succeeded: Boolean,
    val addedCount: Int,
    val error: SubscriptionRefreshError? = null,
)

data class RefreshSummary(
    val total: Int,
    val succeeded: Int,
    val failed: Int,
    val results: List<SubscriptionRefreshResult>,
)

interface ConfigRepository {
    val state: StateFlow<ConfigDataState>

    suspend fun addManualLink(link: String): ConfigMutationResult

    suspend fun addSubscription(
        name: String,
        url: String,
    ): ConfigMutationResult

    suspend fun refreshSubscriptions(): RefreshSummary

    suspend fun deleteProfile(profileId: ProfileId): Boolean

    suspend fun deleteGroup(groupId: ConfigGroupId): Boolean

    suspend fun selectGroup(groupId: ConfigGroupId)

    suspend fun selectProfile(profileId: ProfileId)

    suspend fun updateLatencies(latencies: Map<ProfileId, Int?>)
}
