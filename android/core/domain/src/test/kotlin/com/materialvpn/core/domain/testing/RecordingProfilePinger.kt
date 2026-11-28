package com.materialvpn.core.domain.testing

import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.PingMeasurement
import com.materialvpn.core.domain.repository.ProfilePinger
import java.util.Collections

internal class RecordingProfilePinger(
    private val handler: suspend (VlessProfile) -> PingMeasurement,
) : ProfilePinger {
    val measuredProfiles = Collections.synchronizedList(mutableListOf<VlessProfile>())

    override suspend fun measure(profile: VlessProfile): PingMeasurement {
        measuredProfiles += profile
        return handler(profile)
    }
}
