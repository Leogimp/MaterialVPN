package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.RefreshSummary

class RefreshSubscriptionsUseCase(
    private val configRepository: ConfigRepository,
) {
    suspend fun invoke(): RefreshSummary = configRepository.refreshSubscriptions()
}
