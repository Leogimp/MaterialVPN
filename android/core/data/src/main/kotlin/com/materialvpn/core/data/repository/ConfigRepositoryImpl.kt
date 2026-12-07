package com.materialvpn.core.data.repository

import com.materialvpn.core.data.persistence.AppDataSnapshot
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.persistence.SNAPSHOT_SCHEMA_VERSION
import com.materialvpn.core.data.persistence.SnapshotLoadResult
import com.materialvpn.core.data.persistence.SnapshotStoreError
import com.materialvpn.core.data.persistence.SnapshotWriteResult
import com.materialvpn.core.data.persistence.buildSnapshot
import com.materialvpn.core.data.persistence.toLibrary
import com.materialvpn.core.data.persistence.toSettings
import com.materialvpn.core.data.remote.SubscriptionFetchResult
import com.materialvpn.core.data.remote.SubscriptionRemoteDataSource
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.parser.VlessParser
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.RefreshSummary
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import com.materialvpn.core.domain.repository.SubscriptionRefreshResult
import com.materialvpn.core.domain.subscription.ProfileDeduplicator
import com.materialvpn.core.domain.subscription.SubscriptionParseError
import com.materialvpn.core.domain.subscription.SubscriptionParser
import com.materialvpn.core.domain.util.findProfile
import com.materialvpn.core.domain.util.repairSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI
import java.util.UUID

/**
 * Profile/group repository backed by the shared encrypted snapshot store.
 * All read-modify-write cycles run inside the store's mutation lock; refresh
 * network work happens outside that lock and persists in one batched write.
 */
class ConfigRepositoryImpl(
    private val store: AppDataStore,
    private val subscriptionDataSource: SubscriptionRemoteDataSource,
    scope: CoroutineScope,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val retryDelayMs: Long = 500,
) : ConfigRepository {
    private val _state = MutableStateFlow<ConfigDataState>(ConfigDataState.Loading)
    override val state: StateFlow<ConfigDataState> = _state.asStateFlow()

    init {
        scope.launch { initialize() }
    }

    override suspend fun addManualLink(link: String): ConfigMutationResult {
        val parsed = VlessParser.parse(link.trim())
        val profile =
            (parsed as? VlessParseResult.Success)?.profile
                ?: return ConfigMutationResult.Failure(ConfigFailure.INVALID_PROFILE_LINK)

        return store.withMutationLock {
            val current = currentSnapshot() ?: return@withMutationLock storageFailure()
            val library = current.toLibrary()

            val duplicate =
                library.groups
                    .flatMap(ConfigGroup::profiles)
                    .firstOrNull { ProfileDeduplicator.areDuplicates(it.profile, profile) }
            if (duplicate != null) return@withMutationLock ConfigMutationResult.Duplicate

            val manualGroup =
                library.groups.firstOrNull { it.type == ConfigGroupType.MANUAL }
                    ?: ConfigGroup(
                        id = ConfigGroupId(MANUAL_GROUP_ID),
                        name = MANUAL_GROUP_NAME,
                        type = ConfigGroupType.MANUAL,
                    )
            val storedProfile =
                StoredProfile(id = ProfileId(idGenerator()), groupId = manualGroup.id, profile = profile)
            val groups =
                library.groups.filterNot { it.id == manualGroup.id } +
                    manualGroup.copy(profiles = manualGroup.profiles + storedProfile)
            if (publishAfterPersist(current, library.copy(groups = groups).repairSelection()) == null) {
                return@withMutationLock storageFailure()
            }
            ConfigMutationResult.Success(groupId = manualGroup.id, profileId = storedProfile.id)
        }
    }

    override suspend fun addSubscription(
        name: String,
        url: String,
    ): ConfigMutationResult {
        if (!isValidSubscriptionUrl(url)) {
            return ConfigMutationResult.Failure(ConfigFailure.INVALID_SUBSCRIPTION_URL)
        }
        val result =
            store.withMutationLock {
                val current = currentSnapshot() ?: return@withMutationLock storageFailure()
                val library = current.toLibrary()

                val duplicate =
                    library.groups.firstOrNull {
                        it.type == ConfigGroupType.SUBSCRIPTION && it.url == url
                    }
                if (duplicate != null) return@withMutationLock ConfigMutationResult.Duplicate

                val group =
                    ConfigGroup(
                        id = ConfigGroupId(idGenerator()),
                        name = name,
                        type = ConfigGroupType.SUBSCRIPTION,
                        url = url,
                    )
                // The group is persisted before any network request runs.
                val updated =
                    library
                        .copy(groups = library.groups + group)
                        .copy(selectedGroupId = group.id, selectedProfileId = null)
                        .repairSelection()
                if (publishAfterPersist(current, updated) == null) {
                    return@withMutationLock storageFailure()
                }
                ConfigMutationResult.Success(groupId = group.id)
            }

        // Auto-update the newly added subscription so its configs appear immediately.
        if (result is ConfigMutationResult.Success) {
            runCatching { refreshSubscriptions() }
        }
        return result
    }

    override suspend fun refreshSubscriptions(): RefreshSummary {
        val remoteGroups =
            currentLibrary().groups.filter { group ->
                group.type == ConfigGroupType.SUBSCRIPTION && !group.url.isNullOrBlank()
            }
        if (remoteGroups.isEmpty()) {
            return RefreshSummary(total = 0, succeeded = 0, failed = 0, results = emptyList())
        }

        // Bounded network work stays outside the persistence mutex.
        val fetched =
            coroutineScope {
                val semaphore = Semaphore(MAX_CONCURRENT_FETCHES)
                remoteGroups
                    .map { group ->
                        async { semaphore.withPermit { fetchAndParse(group) } }
                    }.awaitAll()
            }

        return store.withMutationLock { persistRefreshResults(remoteGroups, fetched) }
    }

    override suspend fun deleteProfile(profileId: ProfileId): Boolean =
        store.withMutationLock {
            val current = currentSnapshot() ?: return@withMutationLock false
            val library = current.toLibrary()
            if (library.findProfile(profileId) == null) return@withMutationLock false

            val groups =
                library.groups.mapNotNull { group ->
                    val filtered = group.profiles.filterNot { it.id == profileId }
                    when {
                        filtered.size == group.profiles.size -> group
                        group.type == ConfigGroupType.MANUAL && filtered.isEmpty() -> null
                        else -> group.copy(profiles = filtered)
                    }
                }
            if (publishAfterPersist(current, library.copy(groups = groups).repairSelection()) == null) {
                return@withMutationLock false
            }
            true
        }

    override suspend fun deleteGroup(groupId: ConfigGroupId): Boolean =
        store.withMutationLock {
            val current = currentSnapshot() ?: return@withMutationLock false
            val library = current.toLibrary()
            if (library.groups.none { it.id == groupId }) return@withMutationLock false

            val groups = library.groups.filterNot { it.id == groupId }
            if (publishAfterPersist(current, library.copy(groups = groups).repairSelection()) == null) {
                return@withMutationLock false
            }
            true
        }

    override suspend fun selectGroup(groupId: ConfigGroupId) {
        store.withMutationLock {
            val current = currentSnapshot() ?: return@withMutationLock
            val library = current.toLibrary()
            if (library.groups.none { it.id == groupId }) return@withMutationLock
            val updated = library.copy(selectedGroupId = groupId).repairSelection()
            if (updated != library) publishAfterPersist(current, updated)
        }
    }

    override suspend fun selectProfile(profileId: ProfileId) {
        store.withMutationLock {
            val current = currentSnapshot() ?: return@withMutationLock
            val library = current.toLibrary()
            val target = library.findProfile(profileId) ?: return@withMutationLock
            val updated =
                library
                    .copy(selectedGroupId = target.groupId, selectedProfileId = profileId)
                    .repairSelection()
            if (updated != library) publishAfterPersist(current, updated)
        }
    }

    override suspend fun updateLatencies(latencies: Map<ProfileId, Int?>) {
        if (latencies.isEmpty()) return
        store.withMutationLock {
            val current = currentSnapshot() ?: return@withMutationLock
            val library = current.toLibrary()
            val knownIds = library.groups.flatMap(ConfigGroup::profiles).mapTo(mutableSetOf()) { it.id }
            val applicable = latencies.filterKeys { it in knownIds }
            if (applicable.isEmpty()) return@withMutationLock

            val groups =
                library.groups.map { group ->
                    group.copy(
                        profiles =
                            group.profiles.map { profile ->
                                applicable[profile.id]?.let { latency -> profile.copy(latencyMs = latency) } ?: profile
                            },
                    )
                }
            publishAfterPersist(current, library.copy(groups = groups).repairSelection())
        }
    }

    private suspend fun initialize() {
        when (val loaded = store.load()) {
            is SnapshotLoadResult.Empty -> publish(ConfigLibrary().repairSelection())
            is SnapshotLoadResult.Data -> publish(loaded.snapshot.toLibrary().repairSelection())
            is SnapshotLoadResult.Failure ->
                _state.value = ConfigDataState.Failed(loaded.error.toDataFailure())
        }
    }

    /** Source of truth for each mutation, re-read inside the mutation lock. */
    private suspend fun currentSnapshot(): AppDataSnapshot? =
        when (val loaded = store.load()) {
            is SnapshotLoadResult.Empty -> AppDataSnapshot(schemaVersion = SNAPSHOT_SCHEMA_VERSION)
            is SnapshotLoadResult.Data -> loaded.snapshot
            is SnapshotLoadResult.Failure -> null
        }

    private fun currentLibrary(): ConfigLibrary = (_state.value as? ConfigDataState.Ready)?.library ?: ConfigLibrary()

    private fun storageFailure(): ConfigMutationResult = ConfigMutationResult.Failure(ConfigFailure.STORAGE_FAILURE)

    /**
     * Persists the updated snapshot and publishes only after DataStore accepts
     * the write; a failed write leaves the previously published state intact.
     */
    private suspend fun publishAfterPersist(
        previous: AppDataSnapshot,
        updatedLibrary: ConfigLibrary,
    ): AppDataSnapshot? {
        val updated = buildSnapshot(updatedLibrary, previous.toSettings())
        return when (store.write(updated)) {
            is SnapshotWriteResult.Persisted -> {
                _state.value = ConfigDataState.Ready(updated.toLibrary())
                updated
            }
            is SnapshotWriteResult.Failure -> null
        }
    }

    private fun publish(library: ConfigLibrary) {
        _state.value = ConfigDataState.Ready(library)
    }

    private data class FetchedGroup(
        val group: ConfigGroup,
        val parsed: List<VlessProfile>?,
        val error: SubscriptionRefreshError?,
    )

    private suspend fun fetchAndParse(group: ConfigGroup): FetchedGroup {
        val url = requireNotNull(group.url)
        val outcome = fetchWithRetry(url)
        val body =
            when (outcome) {
                is SubscriptionFetchResult.Success -> outcome.body
                is SubscriptionFetchResult.Failure ->
                    return FetchedGroup(group, parsed = null, error = outcome.error)
            }
        return when (val parsed = SubscriptionParser.parse(body)) {
            is com.materialvpn.core.domain.subscription.SubscriptionParseResult.Success ->
                FetchedGroup(group, parsed = parsed.profiles, error = null)
            is com.materialvpn.core.domain.subscription.SubscriptionParseResult.Failure ->
                FetchedGroup(group, parsed = null, error = parsed.error.toRefreshError())
        }
    }

    private suspend fun fetchWithRetry(url: String): SubscriptionFetchResult {
        val first = subscriptionDataSource.fetch(url)
        if (first is SubscriptionFetchResult.Failure && first.error == SubscriptionRefreshError.NETWORK) {
            delay(retryDelayMs)
            return subscriptionDataSource.fetch(url)
        }
        return first
    }

    private data class GroupUpdate(
        val groupId: ConfigGroupId,
        val profiles: List<StoredProfile>,
        val addedCount: Int,
    )

    private suspend fun persistRefreshResults(
        remoteGroups: List<ConfigGroup>,
        fetched: List<FetchedGroup>,
    ): RefreshSummary {
        val current = currentSnapshot()
        if (current == null) {
            return failedSummary(remoteGroups, fetched, SubscriptionRefreshError.STORAGE)
        }
        val library = current.toLibrary()

        val updates = mutableListOf<GroupUpdate>()
        val failures = mutableListOf<SubscriptionRefreshResult>()
        for (outcome in fetched) {
            val cached = library.groups.firstOrNull { it.id == outcome.group.id } ?: outcome.group
            val error = resolveError(outcome, cached)
            if (error != null) {
                failures.add(
                    SubscriptionRefreshResult(
                        groupId = outcome.group.id,
                        succeeded = false,
                        addedCount = 0,
                        error = error,
                    ),
                )
                continue
            }
            val incoming = ProfileDeduplicator.deduplicate(outcome.parsed.orEmpty())
            val merged = mergeProfiles(cached.profiles, incoming, cached.id)
            updates.add(
                GroupUpdate(
                    groupId = outcome.group.id,
                    profiles = merged,
                    addedCount = merged.size - cached.profiles.size,
                ),
            )
        }

        if (updates.isEmpty()) {
            return RefreshSummary(
                total = remoteGroups.size,
                succeeded = 0,
                failed = fetched.size,
                results = failures,
            )
        }

        val groups =
            library.groups.map { group ->
                val update = updates.firstOrNull { it.groupId == group.id } ?: return@map group
                group.copy(profiles = update.profiles, lastRefreshEpochMs = clock())
            }
        if (publishAfterPersist(current, library.copy(groups = groups).repairSelection()) == null) {
            return failedSummary(remoteGroups, fetched, SubscriptionRefreshError.STORAGE)
        }

        val succeededResults =
            updates.map { update ->
                SubscriptionRefreshResult(
                    groupId = update.groupId,
                    succeeded = true,
                    addedCount = update.addedCount,
                )
            }
        return RefreshSummary(
            total = remoteGroups.size,
            succeeded = updates.size,
            failed = failures.size,
            results =
                remoteGroups.flatMap { group ->
                    // Preserve the original remote-group order in the summary.
                    listOfNotNull(
                        succeededResults.firstOrNull { it.groupId == group.id }
                            ?: failures.firstOrNull { it.groupId == group.id },
                    )
                },
        )
    }

    private fun resolveError(
        outcome: FetchedGroup,
        cached: ConfigGroup,
    ): SubscriptionRefreshError? =
        when {
            outcome.error != null -> outcome.error
            outcome.parsed == null -> SubscriptionRefreshError.NETWORK
            // An empty body keeps cached profiles; with no cache the tab simply stays.
            outcome.parsed.isEmpty() && cached.profiles.isNotEmpty() -> SubscriptionRefreshError.EMPTY_BODY
            else -> null
        }

    /** Existing profiles come first; the first duplicate identity wins. */
    private fun mergeProfiles(
        existing: List<StoredProfile>,
        incoming: List<VlessProfile>,
        groupId: ConfigGroupId,
    ): List<StoredProfile> =
        buildList {
            addAll(existing)
            for (profile in incoming) {
                val duplicate =
                    any { stored -> ProfileDeduplicator.areDuplicates(stored.profile, profile) }
                if (!duplicate) {
                    add(StoredProfile(id = ProfileId(idGenerator()), groupId = groupId, profile = profile))
                }
            }
        }

    private fun failedSummary(
        remoteGroups: List<ConfigGroup>,
        fetched: List<FetchedGroup>,
        error: SubscriptionRefreshError,
    ): RefreshSummary =
        RefreshSummary(
            total = remoteGroups.size,
            succeeded = 0,
            failed = fetched.size,
            results =
                fetched.map { outcome ->
                    SubscriptionRefreshResult(
                        groupId = outcome.group.id,
                        succeeded = false,
                        addedCount = 0,
                        error = outcome.error ?: error,
                    )
                },
        )

    private fun isValidSubscriptionUrl(url: String): Boolean =
        try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null
        } catch (_: Exception) {
            false
        }

    private companion object {
        const val MANUAL_GROUP_ID = "manual"
        const val MANUAL_GROUP_NAME = "Manual"
        const val MAX_CONCURRENT_FETCHES = 4
    }
}

internal fun SnapshotStoreError.toDataFailure(): DataFailure =
    when (this) {
        SnapshotStoreError.KEY_INVALIDATED -> DataFailure.KEY_INVALIDATED
        SnapshotStoreError.CORRUPT_DATA -> DataFailure.CORRUPT_DATA
        SnapshotStoreError.UNSUPPORTED_SCHEMA -> DataFailure.UNSUPPORTED_SCHEMA
        SnapshotStoreError.IO_ERROR -> DataFailure.IO_ERROR
    }

private fun SubscriptionParseError.toRefreshError(): SubscriptionRefreshError =
    when (this) {
        SubscriptionParseError.BODY_TOO_LARGE -> SubscriptionRefreshError.BODY_TOO_LARGE
        SubscriptionParseError.PROFILE_LIMIT_EXCEEDED -> SubscriptionRefreshError.PROFILE_LIMIT_EXCEEDED
        SubscriptionParseError.MALFORMED_BODY -> SubscriptionRefreshError.MALFORMED_BODY
    }
