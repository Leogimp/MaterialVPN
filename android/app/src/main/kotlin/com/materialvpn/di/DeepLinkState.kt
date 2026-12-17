package com.materialvpn.di

import com.materialvpn.core.domain.model.AddSubDeepLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Application-scoped holder for a pending `materialvpn://add-sub` deep link.
 * The activity offers links as they arrive; the navigation host consumes one
 * link by opening Add Config and handing the URL to its view model.
 */
class DeepLinkState {
    private val _pending = MutableStateFlow<AddSubDeepLink?>(null)
    val pending: StateFlow<AddSubDeepLink?> = _pending.asStateFlow()

    fun offer(link: AddSubDeepLink) {
        _pending.value = link
    }

    fun consume(): AddSubDeepLink? = _pending.value.also { _pending.value = null }
}
