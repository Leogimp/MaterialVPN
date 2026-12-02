package com.materialvpn.feature.addconfig

import androidx.lifecycle.SavedStateHandle
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.usecase.ImportConfigUseCase
import com.materialvpn.platform.ConfigImportResult
import com.materialvpn.platform.FakeConfigImportSource
import com.materialvpn.testing.FakeConfigRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddConfigViewModelTest {
    /** A link that passes both [com.materialvpn.core.domain.util.ImportInputParser] and the fake's parser. */
    private val validVlessLink =
        "vless://11111111-2222-3333-4444-555555555555@example.com:8443?security=none&type=tcp#TCP"

    @Before
    fun setupMain() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun draftRestoredFromSavedStateHandle() =
        runTest {
            val saved = SavedStateHandle(mapOf(AddConfigViewModel.DRAFT_KEY to "draft link"))
            val vm = AddConfigViewModel(saved, FakeConfigImportSource(), ImportConfigUseCase(FakeConfigRepository()))
            assertEquals("draft link", vm.state.value.input)
        }

    @Test
    fun inputChangedUpdatesStateAndDraft() =
        runTest {
            val saved = SavedStateHandle()
            val vm = AddConfigViewModel(saved, FakeConfigImportSource(), ImportConfigUseCase(FakeConfigRepository()))
            vm.onEvent(AddConfigEvent.InputChanged("hello"))
            assertEquals("hello", vm.state.value.input)
            assertEquals(true, vm.state.value.canAdd)
            assertEquals("hello", saved.get<String>(AddConfigViewModel.DRAFT_KEY))
        }

    @Test
    fun clipboardImportPopulatesInput() =
        runTest {
            val repo = FakeConfigRepository()
            val fakeSource =
                FakeConfigImportSource(
                    clipboardResult =
                        ConfigImportResult.Parsed(
                            com.materialvpn.core.domain.model.ImportRequest
                                .ProfileLink("vless://abc"),
                        ),
                )
            val vm = AddConfigViewModel(SavedStateHandle(), fakeSource, ImportConfigUseCase(repo))
            vm.onEvent(AddConfigEvent.ImportClipboard)
            advanceUntilIdle()
            assertEquals("vless://abc", vm.state.value.input)
        }

    @Test
    fun qrScannedOnlyPopulatesInput() =
        runTest {
            val repo = FakeConfigRepository()
            val vm = AddConfigViewModel(SavedStateHandle(), FakeConfigImportSource(), ImportConfigUseCase(repo))
            vm.onEvent(AddConfigEvent.QrScanned("vless://qr"))
            assertEquals("vless://qr", vm.state.value.input)
            assertEquals(0, repo.addManualLinkCalls.size)
        }

    @Test
    fun confirmAddSuccessCloses() =
        runTest {
            val repo = FakeConfigRepository()
            val vm = AddConfigViewModel(SavedStateHandle(), FakeConfigImportSource(), ImportConfigUseCase(repo))
            vm.onEvent(AddConfigEvent.InputChanged("https://example.com/sub"))
            vm.onEvent(AddConfigEvent.ConfirmAdd)
            advanceUntilIdle()
            assertEquals(1, repo.addSubscriptionCalls.size)
            assertEquals("", vm.state.value.input)
        }

    @Test
    fun storageFailureShowsStorageFailedNotInvalidLink() =
        runTest {
            val repo = FakeConfigRepository().apply { addFailure = ConfigFailure.STORAGE_FAILURE }
            val vm = AddConfigViewModel(SavedStateHandle(), FakeConfigImportSource(), ImportConfigUseCase(repo))
            vm.onEvent(AddConfigEvent.InputChanged("https://example.com/sub"))
            vm.onEvent(AddConfigEvent.ConfirmAdd)
            advanceUntilIdle()
            val message = vm.state.value.message
            assertEquals(AddConfigMessageKey.STORAGE_FAILED, message?.key)
            assertEquals(false, vm.state.value.isAdding)
            assertEquals(true, vm.state.value.canAdd)
        }

    @Test
    fun storageFailureOnProfileLinkShowsStorageFailedNotInvalidLink() =
        runTest {
            val repo = FakeConfigRepository().apply { addFailure = ConfigFailure.STORAGE_FAILURE }
            val vm = AddConfigViewModel(SavedStateHandle(), FakeConfigImportSource(), ImportConfigUseCase(repo))
            vm.onEvent(AddConfigEvent.InputChanged(validVlessLink))
            vm.onEvent(AddConfigEvent.ConfirmAdd)
            advanceUntilIdle()
            val message = vm.state.value.message
            assertEquals(AddConfigMessageKey.STORAGE_FAILED, message?.key)
            assertNotEquals(AddConfigMessageKey.INVALID_PROFILE_LINK, message?.key)
            assertEquals(1, repo.addManualLinkCalls.size)
        }

    @Test
    fun invalidProfileLinkStillShowsInvalidLinkMessage() =
        runTest {
            val repo = FakeConfigRepository()
            val vm = AddConfigViewModel(SavedStateHandle(), FakeConfigImportSource(), ImportConfigUseCase(repo))
            vm.onEvent(AddConfigEvent.InputChanged("vless://not-base64"))
            vm.onEvent(AddConfigEvent.ConfirmAdd)
            advanceUntilIdle()
            assertEquals(
                AddConfigMessageKey.INVALID_PROFILE_LINK,
                vm.state.value.message
                    ?.key,
            )
            assertEquals(0, repo.addManualLinkCalls.size)
        }
}
