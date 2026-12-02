package com.materialvpn.core.data.persistence

/**
 * Structured snapshot storage failures. Maps 1:1 onto the domain `DataFailure`
 * enum so repositories never leak exception text or file paths to the UI.
 */
enum class SnapshotStoreError {
    KEY_INVALIDATED,
    CORRUPT_DATA,
    UNSUPPORTED_SCHEMA,
    IO_ERROR,
}
