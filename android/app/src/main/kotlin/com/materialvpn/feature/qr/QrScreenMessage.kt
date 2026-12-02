package com.materialvpn.feature.qr

enum class ScreenMessageTone { INFO, ERROR }

enum class QrScreenMessageKey {
    CameraPermissionRationale,
    CameraPermissionDenied,
    CameraPermissionPermanentlyDenied,
    InvalidCode,
    ScanSuccess,
}

data class ScreenMessage(
    val key: QrScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)
