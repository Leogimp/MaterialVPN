package com.materialvpn.feature.qr

sealed interface QrScannerEvent {
    data class PermissionResult(
        val granted: Boolean,
        val permanentlyDenied: Boolean = false,
    ) : QrScannerEvent

    data class PermissionChecked(
        val state: QrPermissionState,
    ) : QrScannerEvent

    data object ToggleTorch : QrScannerEvent

    data class CodeScanned(
        val value: String,
    ) : QrScannerEvent

    data object Cancel : QrScannerEvent

    data object OpenAppSettings : QrScannerEvent
}
