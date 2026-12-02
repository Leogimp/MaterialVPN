package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigSelectionTest {
    @Test
    fun keepsValidSelection() {
        val library = library()
        assertEquals(library.selectedProfileId, library.repairSelection().selectedProfileId)
        assertEquals(ProfileId("manual-2"), library.selectedProfile()?.id)
    }

    @Test
    fun missingProfileFallsBackToFirstProfileInSelectedGroup() {
        val library = library().copy(selectedProfileId = ProfileId("missing"))
        val repaired = library.repairSelection()
        assertEquals(ConfigGroupId("manual"), repaired.selectedGroupId)
        assertEquals(ProfileId("manual-1"), repaired.selectedProfileId)
    }

    @Test
    fun removedGroupPrefersManualThenFirstPopulatedGroup() {
        val noManual =
            library().copy(
                groups = library().groups.filterNot { it.type == ConfigGroupType.MANUAL },
                selectedGroupId = ConfigGroupId("manual"),
                selectedProfileId = ProfileId("manual-1"),
            )
        assertEquals(ConfigGroupId("sub"), noManual.repairSelection().selectedGroupId)
        assertEquals(ProfileId("sub-1"), noManual.repairSelection().selectedProfileId)

        val withManual =
            noManual.copy(
                groups = listOf(noManual.groups.first(), library().groups.first()),
            )
        assertEquals(ConfigGroupId("manual"), withManual.repairSelection().selectedGroupId)
        assertEquals(ProfileId("manual-1"), withManual.repairSelection().selectedProfileId)

        val allEmpty =
            ConfigLibrary(
                groups =
                    listOf(
                        group(ConfigGroupId("empty-sub"), "Empty", ConfigGroupType.SUBSCRIPTION, emptyList()),
                    ),
                selectedGroupId = ConfigGroupId("removed"),
            ).repairSelection()
        assertEquals(ConfigGroupId("empty-sub"), allEmpty.selectedGroupId)
        assertNull(allEmpty.selectedProfileId)
    }

    @Test
    fun emptyLibraryClearsSelection() {
        val repaired =
            ConfigLibrary(
                selectedGroupId = ConfigGroupId("missing"),
                selectedProfileId = ProfileId("missing"),
            ).repairSelection()
        assertNull(repaired.selectedGroupId)
        assertNull(repaired.selectedProfileId)
    }

    @Test
    fun duplicateIdsCannotCreateAmbiguousSelection() {
        val group = group(ConfigGroupId("duplicate"), "Duplicate", ConfigGroupType.SUBSCRIPTION, listOf("one"))
        val duplicatedGroup = ConfigLibrary(groups = listOf(group, group))
        assertNull(duplicatedGroup.repairSelection().selectedGroupId)
        assertNull(duplicatedGroup.findProfile(ProfileId("one")))

        val first = group(ConfigGroupId("first"), "First", ConfigGroupType.MANUAL, listOf("shared"))
        val second = group(ConfigGroupId("second"), "Second", ConfigGroupType.SUBSCRIPTION, listOf("shared"))
        val duplicatedProfile = ConfigLibrary(groups = listOf(first, second))
        assertNull(duplicatedProfile.findProfile(ProfileId("shared")))
        assertNull(duplicatedProfile.repairSelection().selectedProfileId)
    }

    @Test
    fun selectedProfileRequiresMatchingGroupAndProfile() {
        val library = library()
        assertNull(library.copy(selectedGroupId = ConfigGroupId("sub")).selectedProfile())
        assertNull(library.copy(selectedProfileId = ProfileId("sub-1")).selectedProfile())
        val selectedSubscription =
            library.copy(
                selectedGroupId = ConfigGroupId("sub"),
                selectedProfileId = ProfileId("sub-1"),
            )
        assertEquals(ProfileId("sub-1"), selectedSubscription.selectedProfile()?.id)
    }

    private fun library(): ConfigLibrary =
        ConfigLibrary(
            groups =
                listOf(
                    group(ConfigGroupId("manual"), "Manual", ConfigGroupType.MANUAL, listOf("manual-1", "manual-2")),
                    group(ConfigGroupId("empty-sub"), "Empty", ConfigGroupType.SUBSCRIPTION, emptyList()),
                    group(ConfigGroupId("sub"), "Subscription", ConfigGroupType.SUBSCRIPTION, listOf("sub-1")),
                ),
            selectedGroupId = ConfigGroupId("manual"),
            selectedProfileId = ProfileId("manual-2"),
        )

    private fun group(
        id: ConfigGroupId,
        name: String,
        type: ConfigGroupType,
        profileIds: List<String>,
    ): ConfigGroup =
        ConfigGroup(
            id = id,
            name = name,
            type = type,
            url = "https://example.invalid/sub".takeIf { type == ConfigGroupType.SUBSCRIPTION },
            profiles = profileIds.map { StoredProfile(ProfileId(it), id, VlessProfile(name = it)) },
        )
}
