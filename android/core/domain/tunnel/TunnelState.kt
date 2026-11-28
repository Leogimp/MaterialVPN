package com.materialvpn.core.domain.tunnel

enum class TunnelState {
    DISCONNECTED,
    PREPARING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    STOPPING,
    ERROR,
    REVOKED,
}
