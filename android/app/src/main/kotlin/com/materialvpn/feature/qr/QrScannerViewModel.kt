package com.materialvpn.feature.qr

import androidx.lifecycle.ViewModel
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.model.ImportTextMode
import com.materialvpn.core.domain.util.ImportInputParser
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class QrScannerViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(QrScannerUiState())
    val uiState: StateFlow<QrScannerUiState> = _uiState.asStateFlow()

    private val _scannedText = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val scannedText: SharedFlow<String> = _scannedText.asSharedFlow()

    private var hasScanned = false

    fun onEvent(event: QrScannerEvent) {
        when (event) {
            is QrScannerEvent.PermissionResult -> {
                _uiState.update {
                    it.copy(
                        permissionState =
                            when {
                                event.granted -> QrPermissionState.Granted
                                event.permanentlyDenied -> QrPermissionState.PermanentlyDenied
                                else -> QrPermissionState.Denied
                            },
                        message =
                            if (event.granted) {
                                null
                            } else {
                                ScreenMessage(
                                    QrScreenMessageKey.CameraPermissionDenied,
                                    ScreenMessageTone.ERROR,
                                )
                            },
                    )
                }
            }
            is QrScannerEvent.PermissionChecked -> {
                _uiState.update {
                    it.copy(
                        permissionState = event.state,
                        message =
                            if (event.state == QrPermissionState.Granted) {
                                null
                            } else {
                                it.message
                            },
                    )
                }
            }
            is QrScannerEvent.ToggleTorch -> {
                _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
            }
            is QrScannerEvent.CodeScanned -> {
                if (hasScanned) return
                val result = ImportInputParser.parse(event.value, ImportTextMode.QR)
                if (result is ImportRequest.Invalid) {
                    _uiState.update {
                        it.copy(message = ScreenMessage(QrScreenMessageKey.InvalidCode, ScreenMessageTone.ERROR))
                    }
                    return
                }
                hasScanned = true
                _scannedText.tryEmit(event.value)
                _uiState.update {
                    it.copy(message = ScreenMessage(QrScreenMessageKey.ScanSuccess, ScreenMessageTone.INFO))
                }
            }
            is QrScannerEvent.Cancel -> {
                _uiState.update { it.copy(message = null) }
            }
            is QrScannerEvent.OpenAppSettings -> {
                // Handled by route; no state change.
            }
        }
    }

    fun setTorchAvailable(available: Boolean) {
        _uiState.update { it.copy(torchAvailable = available) }
    }

    fun setPermissionState(state: QrPermissionState) {
        _uiState.update { it.copy(permissionState = state) }
    }
}
