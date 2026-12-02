package com.materialvpn.feature.qr

sealed interface QrPermissionState {
    data object Unknown : QrPermissionState

    data object Granted : QrPermissionState

    data object Denied : QrPermissionState

    data object PermanentlyDenied : QrPermissionState
}
