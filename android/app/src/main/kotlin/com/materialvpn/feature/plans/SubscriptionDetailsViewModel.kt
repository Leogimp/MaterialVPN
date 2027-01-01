package com.materialvpn.feature.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar

/** One charged line in the payment history list. */
data class PaymentHistoryEntry(
    /** "Adaptive · Monthly" style product line. */
    val title: String,
    /** "$7.99" charged amount. */
    val amount: String,
    /** Epoch millis of the charge; the screen formats it. */
    val paidOnEpochMs: Long,
    /** Demo payment-method label shown under the title. */
    val method: String,
)

data class SubscriptionDetailsUiState(
    /** False until the first settings snapshot arrives. */
    val loaded: Boolean = false,
    val planId: String = "",
    val planName: String = "",
    val planCycle: String = "",
    val planSinceEpochMs: Long = 0L,
    /** Simulated monthly usage against the plan's fair-use allowance. */
    val usedBytes: Long = 0L,
    val capBytes: Long = 0L,
    /** Start of the billing period that contains "now". */
    val periodStartEpochMs: Long = 0L,
    /** End (next renewal) of the billing period that contains "now". */
    val periodEndEpochMs: Long = 0L,
    val payments: List<PaymentHistoryEntry> = emptyList(),
    /** Cancel-confirmation dialog visibility. */
    val cancelOpen: Boolean = false,
    /** Simulated cancellation round-trip; disables the confirm button. */
    val cancelInFlight: Boolean = false,
    /** Transient confirmation shown after "Download invoice". */
    val invoiceNote: String? = null,
    /**
     * Simulated total connected time across sessions since the plan was
     * activated. Recomputed with fresh "now" every time the page opens.
     */
    val totalSessionsSeconds: Long = 0L,
) {
    val isSubscribed: Boolean get() = planId.isNotEmpty()

    /** 0..1 share of the monthly allowance already used; drives the ring. */
    val usedFraction: Float
        get() = if (capBytes <= 0L) 0f else (usedBytes.toDouble() / capBytes).toFloat().coerceIn(0f, 1f)

    val remainingBytes: Long get() = (capBytes - usedBytes).coerceAtLeast(0L)
}

sealed interface SubscriptionDetailsEvent {
    data object Back : SubscriptionDetailsEvent

    data object OpenCancelDialog : SubscriptionDetailsEvent

    data object DismissCancelDialog : SubscriptionDetailsEvent

    data object ConfirmCancel : SubscriptionDetailsEvent

    data object DownloadInvoice : SubscriptionDetailsEvent

    /** The page was opened: recompute the time-derived values with fresh "now". */
    data object Refresh : SubscriptionDetailsEvent
}

sealed interface SubscriptionDetailsEffect {
    data object Close : SubscriptionDetailsEffect
}

/**
 * Owns the Subscription details page: the active plan, the simulated monthly
 * usage shown in the ring, the payment history derived from the purchase
 * date, and the cancel flow that clears the active plan. The page mirrors the
 * simulated checkout on the Plans tab — nothing is ever really charged and
 * cancelling only clears the stored plan.
 */
class SubscriptionDetailsViewModel(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SubscriptionDetailsUiState())
    val state: StateFlow<SubscriptionDetailsUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<SubscriptionDetailsEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<SubscriptionDetailsEffect> = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            settingsRepository.state.collect { dataState ->
                if (dataState is SettingsDataState.Ready) {
                    publishState(dataState.settings)
                }
            }
        }
    }

    fun onEvent(event: SubscriptionDetailsEvent) {
        when (event) {
            SubscriptionDetailsEvent.Back -> _effects.tryEmit(SubscriptionDetailsEffect.Close)
            SubscriptionDetailsEvent.OpenCancelDialog ->
                _state.value = _state.value.copy(cancelOpen = true)
            SubscriptionDetailsEvent.DismissCancelDialog ->
                _state.value = _state.value.copy(cancelOpen = false)
            SubscriptionDetailsEvent.ConfirmCancel -> confirmCancel()
            SubscriptionDetailsEvent.DownloadInvoice -> showInvoiceNote()
            SubscriptionDetailsEvent.Refresh -> refresh()
        }
    }

    /** The page was just opened: republish from the latest settings snapshot. */
    private fun refresh() {
        (settingsRepository.state.value as? SettingsDataState.Ready)?.settings?.let(::publishState)
    }

    private fun publishState(settings: AppSettings) {
        if (settings.activePlanId.isEmpty()) {
            // Opening the page without a subscription (or after cancelling)
            // leaves an empty state; the screen routes itself back.
            _state.value =
                _state.value.copy(
                    loaded = true,
                    planId = "",
                    planName = "",
                    planCycle = "",
                    planSinceEpochMs = 0L,
                    usedBytes = 0L,
                    capBytes = 0L,
                    periodStartEpochMs = 0L,
                    periodEndEpochMs = 0L,
                    payments = emptyList(),
                    totalSessionsSeconds = 0L,
                    cancelOpen = false,
                    invoiceNote = null,
                )
            return
        }

        val tier = PlanCatalog.tiers().firstOrNull { it.id == settings.activePlanId }
        val yearly = settings.activePlanCycle.equals("yearly", ignoreCase = true)
        val cycleMs = if (yearly) YEAR_MS else MONTH_MS
        val capBytes = (DATA_CAP_GB[settings.activePlanId] ?: DEFAULT_CAP_GB) * BYTES_PER_GB
        val now = System.currentTimeMillis()

        // Roll the billing period forward so the period containing "now" is
        // shown even long after the purchase.
        var periodStart = settings.activePlanSinceEpochMs
        var guard = 0
        while (periodStart + cycleMs <= now && guard < PERIOD_ROLL_GUARD) {
            periodStart += cycleMs
            guard++
        }

        val usedBytes = simulateUsage(settings.activePlanId, capBytes)
        val totalSessionsSeconds =
            simulateSessionSeconds(settings.activePlanId, settings.activePlanSinceEpochMs, now)

        // Every charge since the purchase: the activation charge plus one
        // per elapsed cycle, newest first.
        val price = if (yearly) tier?.yearlyPriceText ?: "" else tier?.monthlyPriceText ?: ""
        val cycleLabel = if (yearly) "Yearly" else "Monthly"
        val charges =
            buildList {
                var chargeAt = settings.activePlanSinceEpochMs
                var index = 0
                while (chargeAt <= now && index < MAX_PAYMENTS) {
                    add(
                        PaymentHistoryEntry(
                            title = "${tier?.name ?: "Plan"} · $cycleLabel",
                            amount = price,
                            paidOnEpochMs = chargeAt,
                            method = DEMO_PAYMENT_METHOD,
                        ),
                    )
                    chargeAt += cycleMs
                    index++
                }
            }.sortedByDescending { it.paidOnEpochMs }

        _state.value =
            _state.value.copy(
                loaded = true,
                planId = settings.activePlanId,
                planName = tier?.name ?: "Plan",
                planCycle = settings.activePlanCycle,
                planSinceEpochMs = settings.activePlanSinceEpochMs,
                usedBytes = usedBytes,
                capBytes = capBytes,
                periodStartEpochMs = periodStart,
                periodEndEpochMs = periodStart + cycleMs,
                payments = charges,
                totalSessionsSeconds = totalSessionsSeconds,
            )
    }

    private fun confirmCancel() {
        val current = _state.value
        if (current.cancelInFlight || !current.isSubscribed) return
        _state.value = current.copy(cancelInFlight = true)
        viewModelScope.launch {
            // Simulated support round-trip, mirroring the checkout delay.
            delay(CANCEL_DELAY_MS)
            val published =
                (settingsRepository.state.value as? SettingsDataState.Ready)?.settings
                    ?: AppSettings()
            settingsRepository.save(
                published.copy(
                    activePlanId = "",
                    activePlanCycle = "",
                    activePlanSinceEpochMs = 0L,
                ),
            )
            _state.value = _state.value.copy(cancelInFlight = false, cancelOpen = false)
            // The page only exists for subscribers; closing routes back to Plans.
            _effects.tryEmit(SubscriptionDetailsEffect.Close)
        }
    }

    private fun showInvoiceNote() {
        val lastPayment = _state.value.payments.firstOrNull() ?: return
        val calendar = Calendar.getInstance().apply { timeInMillis = lastPayment.paidOnEpochMs }
        val month = calendar.getDisplayName(Calendar.MONTH, Calendar.LONG, java.util.Locale.US) ?: ""
        val year = calendar.get(Calendar.YEAR)
        _state.value = _state.value.copy(invoiceNote = "Invoice for $month $year saved (demo)")
        viewModelScope.launch {
            delay(INVOICE_NOTE_CLEAR_MS)
            _state.value = _state.value.copy(invoiceNote = null)
        }
    }

    /**
     * Deterministic per-day pseudo usage between 8% and 86% of the allowance:
     * stable within a day so the ring does not jump while reading, and it
     * creeps along like real consumption.
     */
    private fun simulateUsage(
        planId: String,
        capBytes: Long,
    ): Long {
        val daySeed = System.currentTimeMillis() / DAY_MS
        val seed = Math.abs(daySeed * 31L + planId.hashCode())
        // Scaled so the fraction stays inside [MIN, MAX]: a plain
        // `MIN + seed % SPAN / SPAN` could exceed 100% on some days and pin
        // the usage ring at full.
        val fraction =
            MIN_USAGE_FRACTION +
                (seed % USAGE_SPAN) / USAGE_SPAN * (MAX_USAGE_FRACTION - MIN_USAGE_FRACTION)
        return (capBytes * fraction).toLong()
    }

    /**
     * Simulated total connected time: a deterministic per-plan share of the
     * time elapsed since activation, so it creeps up like real usage but stays
     * stable while reading. Recomputed with fresh "now" each time the page
     * opens (the view model is recreated per visit and [onEvent] [Refresh]).
     */
    private fun simulateSessionSeconds(
        planId: String,
        sinceEpochMs: Long,
        nowMs: Long,
    ): Long {
        val elapsedSeconds = (nowMs - sinceEpochMs).coerceAtLeast(0L) / 1000L
        if (elapsedSeconds <= 0L) return 0L
        val seed = Math.abs(planId.hashCode() * 31L + 17L)
        val fraction = MIN_SESSION_FRACTION + (seed % SESSION_FRACTION_SPAN) / SESSION_FRACTION_SPAN.toDouble()
        return (elapsedSeconds * fraction).toLong()
    }

    private companion object {
        const val MONTH_MS = 365L * 24 * 60 * 60 * 1000 / 12
        const val YEAR_MS = 365L * 24 * 60 * 60 * 1000
        const val DAY_MS = 24L * 60 * 60 * 1000

        // Binary GB so the cap formats back to exactly "500 GB" via DataFormat.
        const val BYTES_PER_GB = 1024L * 1024 * 1024

        /** Simulated monthly fair-use allowance per tier, in GB. */
        const val DEFAULT_CAP_GB = 1_000L
        val DATA_CAP_GB = mapOf("native" to 500L, "adaptive" to 1_000L, "expressive" to 2_000L)

        const val DEMO_PAYMENT_METHOD = "Visa •• 4242"

        const val MIN_USAGE_FRACTION = 0.08
        const val MAX_USAGE_FRACTION = 0.86
        const val USAGE_SPAN = 780.0
        const val MIN_SESSION_FRACTION = 0.25
        const val SESSION_FRACTION_SPAN = 500.0
        const val PERIOD_ROLL_GUARD = 240
        const val MAX_PAYMENTS = 12

        const val CANCEL_DELAY_MS = 1200L
        const val INVOICE_NOTE_CLEAR_MS = 4000L
    }
}
