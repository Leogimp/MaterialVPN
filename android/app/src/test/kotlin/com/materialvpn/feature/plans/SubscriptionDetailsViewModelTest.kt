package com.materialvpn.feature.plans

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.testing.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionDetailsViewModelTest {
    private val subscribedSettings =
        AppSettings(
            activePlanId = "adaptive",
            activePlanCycle = "monthly",
            activePlanSinceEpochMs = System.currentTimeMillis(),
        )

    @Before
    fun setupMain() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun `usage fills part of the ring and leaves the rest`() =
        runTest {
            val viewModel = SubscriptionDetailsViewModel(FakeSettingsRepository(subscribedSettings))
            val state = viewModel.state.value

            assertTrue(state.isSubscribed)
            assertEquals("Adaptive", state.planName)
            assertTrue(state.usedFraction > 0f)
            assertTrue(state.usedFraction < 1f)
            assertEquals(state.capBytes, state.usedBytes + state.remainingBytes)
        }

    @Test
    fun `payment history starts at the purchase date`() =
        runTest {
            val viewModel = SubscriptionDetailsViewModel(FakeSettingsRepository(subscribedSettings))
            val payments = viewModel.state.value.payments

            // A fresh monthly plan was charged once, at activation.
            assertEquals(1, payments.size)
            assertEquals("Adaptive · Monthly", payments.first().title)
            assertEquals("$7.99", payments.first().amount)
            assertEquals(subscribedSettings.activePlanSinceEpochMs, payments.first().paidOnEpochMs)
        }

    @Test
    fun `confirming cancel clears the plan and closes the page`() =
        runTest {
            val repository = FakeSettingsRepository(subscribedSettings)
            val viewModel = SubscriptionDetailsViewModel(repository)
            val effects = mutableListOf<SubscriptionDetailsEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }

            viewModel.onEvent(SubscriptionDetailsEvent.ConfirmCancel)
            // Skip the simulated cancellation round-trip on virtual time.
            testScheduler.advanceUntilIdle()

            assertFalse(viewModel.state.value.isSubscribed)
            assertEquals("", repository.saveCalls.last().activePlanId)
            assertEquals(listOf(SubscriptionDetailsEffect.Close), effects)
        }
}
