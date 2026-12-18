package com.materialvpn.feature.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlansUiState(
    val tiers: List<PlanTier> = PlanCatalog.tiers(),
    val selectedTierId: String? = null,
    /** Yearly billing: two months free; reprices every card and the CTA. */
    val yearly: Boolean = false,
    val activePlanId: String = "",
    val activePlanCycle: String = "",
    val activePlanSinceEpochMs: Long = 0L,
    /** Simulated checkout dialog visibility. */
    val checkoutOpen: Boolean = false,
    /** Payment round-trip in flight; disables the confirm button. */
    val purchaseInFlight: Boolean = false,
) {
    val selectedTier: PlanTier? get() = tiers.firstOrNull { it.id == selectedTierId }

    val activeTier: PlanTier? get() = tiers.firstOrNull { it.id == activePlanId }

    val isSubscribed: Boolean get() = activePlanId.isNotEmpty()

    val selectedTierIsCurrentPlan: Boolean
        get() = selectedTierId != null && selectedTierId == activePlanId

    /**
     * How the CTA for a tier is framed relative to the active plan: upgrading
     * or downgrading when subscribed, plain subscribing otherwise.
     */
    fun actionFor(tierId: String): PlanTierAction {
        if (!isSubscribed) return PlanTierAction.SUBSCRIBE
        val activeIndex = tiers.indexOfFirst { it.id == activePlanId }
        val index = tiers.indexOfFirst { it.id == tierId }
        if (activeIndex < 0 || index < 0) return PlanTierAction.SUBSCRIBE
        if (index == activeIndex) return PlanTierAction.CURRENT
        return if (index > activeIndex) PlanTierAction.UPGRADE else PlanTierAction.DOWNGRADE
    }

    private fun selectedTierAction(): PlanTierAction =
        selectedTier?.let { actionFor(it.id) } ?: PlanTierAction.SUBSCRIBE

    /** "Upgrade to Expressive · $12.99 /mo" style CTA label. */
    val ctaLabel: String
        get() {
            val tier = selectedTier ?: return "Choose a plan"
            val unit = if (yearly) "/yr" else "/mo"
            val price = if (yearly) tier.yearlyPriceText else tier.monthlyPriceText
            return when (selectedTierAction()) {
                PlanTierAction.CURRENT -> "Current plan"
                PlanTierAction.UPGRADE -> "Upgrade to ${tier.name} · $price $unit"
                PlanTierAction.DOWNGRADE -> "Downgrade to ${tier.name} · $price $unit"
                PlanTierAction.SUBSCRIBE -> "Subscribe to ${tier.name} · $price $unit"
            }
        }
}

/** CTA framing of a tier relative to the user's active plan. */
enum class PlanTierAction {
    CURRENT,
    UPGRADE,
    DOWNGRADE,
    SUBSCRIBE,
}

sealed interface PlansEvent {
    data class SelectTier(
        val tierId: String,
    ) : PlansEvent

    data class SetYearly(
        val yearly: Boolean,
    ) : PlansEvent

    data object OpenCheckout : PlansEvent

    data object CloseCheckout : PlansEvent

    data object ConfirmPurchase : PlansEvent

    /** Opens the subscription-details page (current-plan card tap). */
    data object OpenSubscriptionDetails : PlansEvent
}

/**
 * Owns the Plans page state: tier selection, billing cycle, and the simulated
 * purchase flow that persists the active plan through [SettingsRepository].
 * The checkout mirrors the Windows client: a confirm dialog, a short payment
 * round-trip, then an immediately active plan (nothing is ever charged).
 */
class PlansViewModel(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(PlansUiState())
    val state: StateFlow<PlansUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.state.collect { dataState ->
                if (dataState is SettingsDataState.Ready) {
                    val settings = dataState.settings
                    _state.value =
                        _state.value.copy(
                            activePlanId = settings.activePlanId,
                            activePlanCycle = settings.activePlanCycle,
                            activePlanSinceEpochMs = settings.activePlanSinceEpochMs,
                            // Default selection: the active plan, else the
                            // featured "Best value" tier.
                            selectedTierId =
                                _state.value.selectedTierId
                                    ?: settings.activePlanId.ifEmpty { null }
                                    ?: _state.value.tiers
                                        .firstOrNull { it.isFeatured }
                                        ?.id,
                            yearly = settings.activePlanCycle.equals("yearly", ignoreCase = true),
                        )
                }
            }
        }
    }

    fun onEvent(event: PlansEvent) {
        when (event) {
            is PlansEvent.SelectTier -> _state.value = _state.value.copy(selectedTierId = event.tierId)
            is PlansEvent.SetYearly -> _state.value = _state.value.copy(yearly = event.yearly)
            PlansEvent.OpenSubscriptionDetails -> Unit // Navigation side effect, handled by the route.
            PlansEvent.OpenCheckout -> {
                val state = _state.value
                if (state.selectedTier == null || state.selectedTierIsCurrentPlan) return
                _state.value = state.copy(checkoutOpen = true)
            }
            PlansEvent.CloseCheckout -> _state.value = _state.value.copy(checkoutOpen = false)
            PlansEvent.ConfirmPurchase -> confirmPurchase()
        }
    }

    private fun confirmPurchase() {
        val current = _state.value
        val tier = current.selectedTier ?: return
        if (current.purchaseInFlight) return
        _state.value = current.copy(purchaseInFlight = true)
        viewModelScope.launch {
            // Simulated payment round-trip: the confirm button stays disabled
            // until this resolves.
            delay(PAYMENT_DELAY_MS)
            val cycle = if (_state.value.yearly) "yearly" else "monthly"
            val published =
                (settingsRepository.state.value as? SettingsDataState.Ready)?.settings
                    ?: AppSettings()
            val updated =
                published.copy(
                    activePlanId = tier.id,
                    activePlanCycle = cycle,
                    activePlanSinceEpochMs = System.currentTimeMillis(),
                )
            settingsRepository.save(updated)
            _state.value =
                _state.value.copy(
                    activePlanId = updated.activePlanId,
                    activePlanCycle = updated.activePlanCycle,
                    activePlanSinceEpochMs = updated.activePlanSinceEpochMs,
                    checkoutOpen = false,
                    purchaseInFlight = false,
                )
        }
    }

    private companion object {
        const val PAYMENT_DELAY_MS = 1400L
    }
}
