package com.materialvpn.testing

import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.PingMeasurement
import com.materialvpn.core.domain.repository.PingOutcome
import com.materialvpn.core.domain.repository.ProfilePinger
import java.util.Collections

class FakeProfilePinger : ProfilePinger {
    var measureHandler: suspend (VlessProfile) -> PingMeasurement = { PingMeasurement(10, PingOutcome.SUCCESS) }
    val measuredProfiles = Collections.synchronizedList(mutableListOf<VlessProfile>())

    override suspend fun measure(profile: VlessProfile): PingMeasurement {
        measuredProfiles += profile
        return measureHandler(profile)
    }
}
