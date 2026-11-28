package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile

/** Resolves a deterministic selection without changing group or profile contents. */
fun ConfigLibrary.repairSelection(): ConfigLibrary {
    val groupIdCounts = groups.groupingBy(ConfigGroup::id).eachCount()
    val profileIdCounts = groups.flatMap(ConfigGroup::profiles).groupingBy(StoredProfile::id).eachCount()
    val uniqueGroups = groups.filter { groupIdCounts[it.id] == 1 }
    val selectedGroup = uniqueGroups.firstOrNull { it.id == selectedGroupId }
    val group =
        selectedGroup ?: run {
            val manual = uniqueGroups.firstOrNull { it.type == ConfigGroupType.MANUAL && it.hasProfiles() }
            manual ?: uniqueGroups.firstOrNull(ConfigGroup::hasProfiles) ?: uniqueGroups.firstOrNull()
        }

    return copy(
        selectedGroupId = group?.id,
        selectedProfileId = group?.firstSelectableProfile(selectedProfileId, profileIdCounts),
    )
}

fun ConfigLibrary.selectedProfile(): StoredProfile? {
    val groupId = selectedGroupId ?: return null
    val profileId = selectedProfileId ?: return null
    val groupIdCounts = groups.groupingBy(ConfigGroup::id).eachCount()
    if (groupIdCounts[groupId] != 1) return null
    val profileIdCounts = groups.flatMap(ConfigGroup::profiles).groupingBy(StoredProfile::id).eachCount()
    if (profileIdCounts[profileId] != 1) return null
    return groups
        .flatMap { group -> group.profiles.filter { it.id == profileId && it.groupId == groupId } }
        .singleOrNull()
}

fun ConfigLibrary.findProfile(profileId: ProfileId): StoredProfile? {
    val groupIdCounts = groups.groupingBy(ConfigGroup::id).eachCount()
    if (groupIdCounts.any { (_, count) -> count > 1 }) return null
    return groups
        .flatMap { group -> group.profiles.filter { it.id == profileId && it.groupId == group.id } }
        .singleOrNull()
}

private fun ConfigGroup.hasProfiles(): Boolean = profiles.any { it.groupId == id }

private fun ConfigGroup.firstSelectableProfile(
    preferredProfileId: ProfileId?,
    profileIdCounts: Map<ProfileId, Int>,
): ProfileId? {
    val preferred =
        preferredProfileId?.let { preferredId ->
            profiles.firstOrNull { it.id == preferredId && it.groupId == id }
        }
    if (preferred != null && profileIdCounts[preferred.id] == 1) return preferred.id
    return profiles
        .firstOrNull { it.groupId == id && profileIdCounts[it.id] == 1 }
        ?.id
}
