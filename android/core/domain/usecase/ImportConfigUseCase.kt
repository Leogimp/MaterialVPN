package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ImportFailure
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.repository.ConfigRepository

class ImportConfigUseCase(
    private val configRepository: ConfigRepository,
) {
    suspend fun invoke(request: ImportRequest): ConfigMutationResult =
        when (request) {
            is ImportRequest.ProfileLink -> configRepository.addManualLink(request.link)
            is ImportRequest.SubscriptionUrl -> configRepository.addSubscription(defaultName(), request.url)
            is ImportRequest.Invalid -> ConfigMutationResult.Failure(request.reason.toConfigFailure())
        }

    private fun defaultName(): String {
        val library = (configRepository.state.value as? ConfigDataState.Ready)?.library
        val subscriptionCount = library?.groups?.count { it.type == ConfigGroupType.SUBSCRIPTION } ?: 0
        return "Sub ${subscriptionCount + 1}"
    }
}

private fun ImportFailure.toConfigFailure(): ConfigFailure =
    when (this) {
        ImportFailure.EMPTY_INPUT,
        ImportFailure.UNSUPPORTED_SCHEME,
        ImportFailure.INVALID_PROFILE_LINK,
        -> ConfigFailure.INVALID_PROFILE_LINK

        ImportFailure.INVALID_SUBSCRIPTION_URL -> ConfigFailure.INVALID_SUBSCRIPTION_URL
    }
