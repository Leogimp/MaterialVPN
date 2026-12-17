package com.materialvpn.feature.addconfig

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.ImportFailure
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.model.ImportTextMode
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.usecase.ImportConfigUseCase
import com.materialvpn.core.domain.util.ImportInputParser
import com.materialvpn.platform.ConfigImportResult
import com.materialvpn.platform.ConfigImportSource
import com.materialvpn.platform.ImportDocument
import com.materialvpn.platform.ImportReadFailure
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ScreenMessageTone { INFO, ERROR }

interface ScreenMessageKey

data class ScreenMessage(
    val key: ScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)

enum class AddConfigMessageKey : ScreenMessageKey {
    READ_TOO_LARGE,
    READ_UNREADABLE,
    CLIPBOARD_UNAVAILABLE,
    INVALID_PROFILE_LINK,
    INVALID_SUBSCRIPTION_URL,
    DUPLICATE,
    STORAGE_FAILED,
    QR_IMPORTED,
    IMPORT_SUCCESS,
    BLANK_INPUT,
}

data class AddConfigUiState(
    val input: String = "",
    val message: ScreenMessage? = null,
    val isAdding: Boolean = false,
    val canAdd: Boolean = false,
)

sealed interface AddConfigEvent {
    data class InputChanged(
        val value: String,
    ) : AddConfigEvent

    data object ScanQr : AddConfigEvent

    data class DocumentSelected(
        val uri: android.net.Uri,
    ) : AddConfigEvent

    data object ImportClipboard : AddConfigEvent

    data object ConfirmAdd : AddConfigEvent

    data object Cancel : AddConfigEvent

    data object DismissMessage : AddConfigEvent

    data class QrScanned(
        val value: String,
    ) : AddConfigEvent
}

sealed interface AddConfigEffect {
    data object Close : AddConfigEffect

    data object OpenQrScanner : AddConfigEffect
}

class AddConfigViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val importSource: ConfigImportSource,
    private val importConfigUseCase: ImportConfigUseCase,
) : ViewModel() {
    companion object {
        const val DRAFT_KEY = "add_config_input"
    }

    private val _state =
        MutableStateFlow(
            AddConfigUiState(
                input = savedStateHandle.get<String>(DRAFT_KEY).orEmpty(),
            ).let { it.copy(canAdd = it.input.isNotBlank()) },
        )
    val state: StateFlow<AddConfigUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<AddConfigEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<AddConfigEffect> = _effects.asSharedFlow()

    fun onEvent(event: AddConfigEvent) {
        when (event) {
            is AddConfigEvent.InputChanged -> onInputChanged(event.value)
            AddConfigEvent.ScanQr -> _effects.tryEmit(AddConfigEffect.OpenQrScanner)
            is AddConfigEvent.DocumentSelected -> onDocumentSelected(event.uri)
            AddConfigEvent.ImportClipboard -> onImportClipboard()
            AddConfigEvent.ConfirmAdd -> onConfirmAdd()
            AddConfigEvent.Cancel -> _effects.tryEmit(AddConfigEffect.Close)
            AddConfigEvent.DismissMessage -> _state.update { it.copy(message = null) }
            is AddConfigEvent.QrScanned -> onQrScanned(event.value)
        }
    }

    fun onQrScanned(value: String) {
        _state.update { current ->
            current.copy(
                input = value,
                canAdd = value.isNotBlank() && !current.isAdding,
                message = ScreenMessage(AddConfigMessageKey.QR_IMPORTED, ScreenMessageTone.INFO),
            )
        }
        savedStateHandle[DRAFT_KEY] = value
    }

    /** Prefills the input from a `materialvpn://add-sub` deep link (no toast). */
    fun onDeepLinkImported(url: String) {
        _state.update { current ->
            current.copy(
                input = url,
                canAdd = url.isNotBlank() && !current.isAdding,
            )
        }
        savedStateHandle[DRAFT_KEY] = url
    }

    private fun onInputChanged(value: String) {
        savedStateHandle[DRAFT_KEY] = value
        _state.update { current ->
            current.copy(
                input = value,
                canAdd = value.isNotBlank() && !current.isAdding,
                message = null,
            )
        }
    }

    private fun onDocumentSelected(uri: android.net.Uri) {
        viewModelScope.launch {
            val document = ImportDocument(uri.toString())
            when (val result = importSource.importDocument(document)) {
                is ConfigImportResult.Parsed -> applyParsed(result.request, fromClipboard = false)
                is ConfigImportResult.ReadFailed -> applyReadFailure(result.failure)
            }
        }
    }

    private fun onImportClipboard() {
        viewModelScope.launch {
            when (val result = importSource.importClipboard()) {
                is ConfigImportResult.Parsed -> applyParsed(result.request, fromClipboard = true)
                is ConfigImportResult.ReadFailed -> applyReadFailure(result.failure)
            }
        }
    }

    private fun applyParsed(
        request: ImportRequest,
        fromClipboard: Boolean,
    ) {
        when (request) {
            is ImportRequest.ProfileLink -> {
                _state.update { current ->
                    current.copy(
                        input = request.link,
                        canAdd = request.link.isNotBlank() && !current.isAdding,
                        message = ScreenMessage(AddConfigMessageKey.IMPORT_SUCCESS, ScreenMessageTone.INFO),
                    )
                }
                savedStateHandle[DRAFT_KEY] = request.link
            }
            is ImportRequest.SubscriptionUrl -> {
                _state.update { current ->
                    current.copy(
                        input = request.url,
                        canAdd = request.url.isNotBlank() && !current.isAdding,
                        message = ScreenMessage(AddConfigMessageKey.IMPORT_SUCCESS, ScreenMessageTone.INFO),
                    )
                }
                savedStateHandle[DRAFT_KEY] = request.url
            }
            is ImportRequest.Invalid -> {
                val key =
                    when (request.reason) {
                        ImportFailure.INVALID_PROFILE_LINK -> AddConfigMessageKey.INVALID_PROFILE_LINK
                        ImportFailure.INVALID_SUBSCRIPTION_URL -> AddConfigMessageKey.INVALID_SUBSCRIPTION_URL
                        ImportFailure.EMPTY_INPUT -> AddConfigMessageKey.INVALID_PROFILE_LINK
                        ImportFailure.UNSUPPORTED_SCHEME -> AddConfigMessageKey.INVALID_PROFILE_LINK
                    }
                _state.update { it.copy(message = ScreenMessage(key, ScreenMessageTone.ERROR)) }
            }
        }
    }

    private fun applyReadFailure(failure: ImportReadFailure) {
        val key =
            when (failure) {
                ImportReadFailure.TOO_LARGE -> AddConfigMessageKey.READ_TOO_LARGE
                ImportReadFailure.UNREADABLE -> AddConfigMessageKey.READ_UNREADABLE
                ImportReadFailure.CLIPBOARD_UNAVAILABLE -> AddConfigMessageKey.CLIPBOARD_UNAVAILABLE
            }
        _state.update { it.copy(message = ScreenMessage(key, ScreenMessageTone.ERROR)) }
    }

    private fun onConfirmAdd() {
        val current = _state.value
        if (current.isAdding) return
        if (current.input.isBlank()) {
            // Explain what is missing instead of silently ignoring the press.
            _state.update {
                it.copy(message = ScreenMessage(AddConfigMessageKey.BLANK_INPUT, ScreenMessageTone.ERROR))
            }
            return
        }
        _state.update { it.copy(isAdding = true, canAdd = false) }
        viewModelScope.launch {
            val request = ImportInputParser.parse(current.input, ImportTextMode.MANUAL)
            val result = importConfigUseCase.invoke(request)
            when (result) {
                is ConfigMutationResult.Success -> {
                    savedStateHandle.remove<String>(DRAFT_KEY)
                    _state.update { it.copy(input = "", isAdding = false, canAdd = false, message = null) }
                    _effects.tryEmit(AddConfigEffect.Close)
                }
                ConfigMutationResult.Duplicate -> {
                    _state.update {
                        it.copy(
                            isAdding = false,
                            canAdd = it.input.isNotBlank(),
                            message = ScreenMessage(AddConfigMessageKey.DUPLICATE, ScreenMessageTone.ERROR),
                        )
                    }
                }
                is ConfigMutationResult.Failure -> {
                    val key =
                        when (result.error) {
                            ConfigFailure.INVALID_PROFILE_LINK -> AddConfigMessageKey.INVALID_PROFILE_LINK
                            ConfigFailure.INVALID_SUBSCRIPTION_URL -> AddConfigMessageKey.INVALID_SUBSCRIPTION_URL
                            ConfigFailure.STORAGE_FAILURE -> AddConfigMessageKey.STORAGE_FAILED
                            // The repository reports duplicates as a dedicated result, but
                            // map the failure value to its own message for exhaustiveness.
                            ConfigFailure.DUPLICATE -> AddConfigMessageKey.DUPLICATE
                        }
                    _state.update {
                        it.copy(
                            isAdding = false,
                            canAdd = it.input.isNotBlank(),
                            message = ScreenMessage(key, ScreenMessageTone.ERROR),
                        )
                    }
                }
            }
        }
    }
}
