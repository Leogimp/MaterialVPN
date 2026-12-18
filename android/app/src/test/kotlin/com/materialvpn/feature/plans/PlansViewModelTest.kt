package com.materialvpn.feature.plans

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.testing.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlansViewModelTest {
    @Before
    fun setupMain() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun `without a plan every tier frames a plain subscribe`() =
        runTest {
            val viewModel = PlansViewModel(FakeSettingsRepository(AppSettings()))

            assertEquals(PlanTierAction.SUBSCRIBE, viewModel.state.value.actionFor("adaptive"))
            assertEquals("Subscribe to Expressive · $12.99 /mo", viewModel.state.value.ctaLabel)
        }

    @Test
    fun `with a plan lower tiers are downgrades and higher tiers are upgrades`() =
        runTest {
            val viewModel =
                PlansViewModel(
                    FakeSettingsRepository(
                        AppSettings(
                            activePlanId = "adaptive",
                            activePlanCycle = "monthly",
                            activePlanSinceEpochMs = 1L,
                        ),
                    ),
                )

            assertEquals(PlanTierAction.UPGRADE, viewModel.state.value.actionFor("expressive"))
            assertEquals(PlanTierAction.DOWNGRADE, viewModel.state.value.actionFor("native"))
            assertEquals(PlanTierAction.CURRENT, viewModel.state.value.actionFor("adaptive"))
        }

    @Test
    fun `cta label frames the selection relative to the active plan`() =
        runTest {
            val viewModel =
                PlansViewModel(
                    FakeSettingsRepository(
                        AppSettings(
                            activePlanId = "adaptive",
                            activePlanCycle = "monthly",
                            activePlanSinceEpochMs = 1L,
                        ),
                    ),
                )
            viewModel.onEvent(PlansEvent.SelectTier("expressive"))
            assertEquals("Upgrade to Expressive · $12.99 /mo", viewModel.state.value.ctaLabel)

            viewModel.onEvent(PlansEvent.SelectTier("native"))
            assertEquals("Downgrade to Native · $3.99 /mo", viewModel.state.value.ctaLabel)

            viewModel.onEvent(PlansEvent.SelectTier("adaptive"))
            assertEquals("Current plan", viewModel.state.value.ctaLabel)
        }
}
