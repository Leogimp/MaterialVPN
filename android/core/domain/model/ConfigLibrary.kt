package com.materialvpn.core.domain.model

@JvmInline
value class ProfileId(val value: String)

@JvmInline
value class ConfigGroupId(val value: String)

enum class ConfigGroupType {
    MANUAL,
    SUBSCRIPTION,
}

data class StoredProfile(
    val id: ProfileId,
    val groupId: ConfigGroupId,
    val profile: VlessProfile,
    val latencyMs: Int? = null,
)

data class ConfigGroup(
    val id: ConfigGroupId,
    val name: String,
    val type: ConfigGroupType,
    val url: String? = null,
    val profiles: List<StoredProfile> = emptyList(),
    val lastRefreshEpochMs: Long? = null,
)

data class ConfigLibrary(
    val groups: List<ConfigGroup> = emptyList(),
    val selectedGroupId: ConfigGroupId? = null,
    val selectedProfileId: ProfileId? = null,
)
