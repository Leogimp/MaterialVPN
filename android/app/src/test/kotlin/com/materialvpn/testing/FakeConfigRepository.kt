package com.materialvpn.testing

import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.model.ImportTextMode
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.parser.VlessParser
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.RefreshSummary
import com.materialvpn.core.domain.repository.SubscriptionRefreshResult
import com.materialvpn.core.domain.subscription.ProfileDeduplicator
import com.materialvpn.core.domain.util.ImportInputParser
import com.materialvpn.core.domain.util.findProfile
import com.materialvpn.core.domain.util.repairSelection
import com.materialvpn.core.domain.util.selectedProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** In-memory repository with the same selection and validation rules as the production port. */
class FakeConfigRepository(
    initialLibrary: ConfigLibrary = ConfigLibrary(),
) : ConfigRepository {
    private val mutableState =
        MutableStateFlow<ConfigDataState>(ConfigDataState.Ready(initialLibrary.repairSelection()))
    private val mutex = Mutex()
    override val state: StateFlow<ConfigDataState> = mutableState

    var refreshSummary: RefreshSummary? = null

    /** When set, add calls fail with this [ConfigFailure] instead of mutating the library. */
    var addFailure: ConfigFailure? = null
    val addManualLinkCalls = mutableListOf<String>()
    val addSubscriptionCalls = mutableListOf<Pair<String, String>>()
    val deleteProfileCalls = mutableListOf<ProfileId>()
    val deleteGroupCalls = mutableListOf<ConfigGroupId>()
    val selectGroupCalls = mutableListOf<ConfigGroupId>()
    val selectProfileCalls = mutableListOf<ProfileId>()
    val latencyBatches = mutableListOf<Map<ProfileId, Int?>>()

    val library: ConfigLibrary
        get() = (state.value as? ConfigDataState.Ready)?.library ?: ConfigLibrary()

    override suspend fun addManualLink(link: String): ConfigMutationResult {
        return mutex.withLock {
            addManualLinkCalls += link
            addFailure?.let { return@withLock ConfigMutationResult.Failure(it) }
            val parsed = VlessParser.parse(link)
            val profile =
                (parsed as? VlessParseResult.Success)?.profile
                    ?: return@withLock ConfigMutationResult.Failure(ConfigFailure.INVALID_PROFILE_LINK)
            val current = library
            val duplicate =
                current.groups
                    .flatMap(ConfigGroup::profiles)
                    .any { ProfileDeduplicator.areDuplicates(it.profile, profile) }
            if (duplicate) {
                return@withLock ConfigMutationResult.Duplicate
            }

            val manualGroup = current.groups.firstOrNull { it.type == ConfigGroupType.MANUAL }
            val groupId = manualGroup?.id ?: uniqueGroupId(current)
            val profileId = uniqueProfileId(current)
            val storedProfile = StoredProfile(profileId, groupId, profile)
            val groups =
                if (manualGroup == null) {
                    current.groups +
                        ConfigGroup(
                            groupId,
                            "Manual",
                            ConfigGroupType.MANUAL,
                            profiles = listOf(storedProfile),
                        )
                } else {
                    current.groups.map { group ->
                        if (group.id == groupId) group.copy(profiles = group.profiles + storedProfile) else group
                    }
                }
            publishLibrary(
                current
                    .copy(groups = groups, selectedGroupId = groupId, selectedProfileId = profileId)
                    .repairSelection(),
            )
            return@withLock ConfigMutationResult.Success(groupId, profileId)
        }
    }

    override suspend fun addSubscription(
        name: String,
        url: String,
    ): ConfigMutationResult {
        return mutex.withLock {
            addSubscriptionCalls += name to url
            addFailure?.let { return@withLock ConfigMutationResult.Failure(it) }
            val request = ImportInputParser.parse(url, ImportTextMode.MANUAL)
            if (request !is ImportRequest.SubscriptionUrl) {
                return@withLock ConfigMutationResult.Failure(ConfigFailure.INVALID_SUBSCRIPTION_URL)
            }
            val current = library
            val groupId = uniqueGroupId(current)
            val group =
                ConfigGroup(
                    id = groupId,
                    name =
                        name.ifBlank {
                            "Sub ${current.groups.count { it.type == ConfigGroupType.SUBSCRIPTION } + 1}"
                        },
                    type = ConfigGroupType.SUBSCRIPTION,
                    url = request.url,
                )
            publishLibrary(
                current.copy(
                    groups = current.groups + group,
                    selectedGroupId = groupId,
                    selectedProfileId = null,
                ),
            )
            return@withLock ConfigMutationResult.Success(groupId)
        }
    }

    override suspend fun refreshSubscriptions(): RefreshSummary {
        refreshSummary?.let { return it }
        val groups = library.groups.filter { it.type == ConfigGroupType.SUBSCRIPTION }
        return RefreshSummary(
            total = groups.size,
            succeeded = groups.size,
            failed = 0,
            results = groups.map { SubscriptionRefreshResult(it.id, true, 0) },
        )
    }

    override suspend fun deleteProfile(profileId: ProfileId): Boolean {
        return mutex.withLock {
            deleteProfileCalls += profileId
            val current = library
            val storedProfile = current.findProfile(profileId) ?: return@withLock false
            val groups =
                current.groups.mapNotNull { group ->
                    if (group.id != storedProfile.groupId) {
                        group
                    } else {
                        val remaining = group.profiles.filterNot { it.id == profileId }
                        when {
                            remaining.isNotEmpty() -> group.copy(profiles = remaining)
                            group.type == ConfigGroupType.SUBSCRIPTION -> group.copy(profiles = emptyList())
                            else -> null
                        }
                    }
                }
            publishLibrary(current.copy(groups = groups).repairSelection())
            return@withLock true
        }
    }

    override suspend fun deleteGroup(groupId: ConfigGroupId): Boolean {
        return mutex.withLock {
            deleteGroupCalls += groupId
            val current = library
            if (current.groups.none { it.id == groupId }) return@withLock false
            val groups = current.groups.filterNot { it.id == groupId }
            publishLibrary(current.copy(groups = groups).repairSelection())
            return@withLock true
        }
    }

    override suspend fun selectGroup(groupId: ConfigGroupId) {
        mutex.withLock {
            selectGroupCalls += groupId
            val current = library
            if (current.groups.count { it.id == groupId } != 1) return@withLock
            val selected = current.selectedProfile()
            val keepProfileId = selected?.takeIf { it.groupId == groupId }?.id
            publishLibrary(
                current.copy(selectedGroupId = groupId, selectedProfileId = keepProfileId).repairSelection(),
            )
        }
    }

    override suspend fun selectProfile(profileId: ProfileId) {
        mutex.withLock {
            selectProfileCalls += profileId
            val current = library
            val profile = current.findProfile(profileId) ?: return@withLock
            publishLibrary(
                current.copy(selectedGroupId = profile.groupId, selectedProfileId = profileId).repairSelection(),
            )
        }
    }

    override suspend fun updateLatencies(latencies: Map<ProfileId, Int?>) {
        mutex.withLock {
            latencyBatches += latencies.toMap()
            val current = library
            val idCounts =
                current.groups
                    .flatMap(ConfigGroup::profiles)
                    .groupingBy(StoredProfile::id)
                    .eachCount()
            val groups =
                current.groups.map { group ->
                    group.copy(
                        profiles =
                            group.profiles.map { storedProfile ->
                                if (idCounts[storedProfile.id] == 1 && storedProfile.id in latencies) {
                                    storedProfile.copy(latencyMs = latencies[storedProfile.id])
                                } else {
                                    storedProfile
                                }
                            },
                    )
                }
            publishLibrary(current.copy(groups = groups))
        }
    }

    fun publish(state: ConfigDataState) {
        mutableState.value = state
    }

    fun reset(library: ConfigLibrary) {
        mutableState.value = ConfigDataState.Ready(library.repairSelection())
    }

    private fun publishLibrary(library: ConfigLibrary) {
        mutableState.value = ConfigDataState.Ready(library)
    }

    private fun uniqueGroupId(library: ConfigLibrary): ConfigGroupId =
        ConfigGroupId(generateId(library.groups.map { it.id.value }))

    private fun uniqueProfileId(library: ConfigLibrary): ProfileId =
        ProfileId(generateId(library.groups.flatMap(ConfigGroup::profiles).map { it.id.value }))
}

private fun generateId(existing: List<String>): String =
    generateSequence { UUID.randomUUID().toString() }.first { it !in existing }
