package com.materialvpn.feature.qr

data class QrScannerUiState(
    val permissionState: QrPermissionState = QrPermissionState.Unknown,
    val torchEnabled: Boolean = false,
    val torchAvailable: Boolean = false,
    val message: ScreenMessage? = null,
)
