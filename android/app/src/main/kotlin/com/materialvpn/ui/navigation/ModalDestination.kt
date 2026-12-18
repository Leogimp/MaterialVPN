package com.materialvpn.ui.navigation

/**
 * Full-screen modal destinations. They hide the adaptive navigation surface
 * and handle the system-bar insets themselves.
 */
enum class ModalDestination(
    val route: String,
) {
    ADD_CONFIG(route = "add_config"),
    QR_SCANNER(route = "qr_scanner"),
    SUBSCRIPTION_DETAILS(route = "subscription_details"),
}
