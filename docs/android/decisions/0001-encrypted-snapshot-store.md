# ADR 0001: Encrypted Snapshot Store

## Status

Accepted for the complete frontend port.

## Context

Windows stores profiles and subscription URLs in plaintext JSON. Android will hold the same credentials plus subscription tokens in app-private storage. The frontend needs durable profiles, subscriptions, settings, selections, and latency without adding a VPN backend.

A single encrypted snapshot matches the current whole-file storage model and keeps profile/settings mutations transactional. Room with SQLCipher would add native dependencies and schema tooling before the frontend needs them.

## Decision

Use DataStore with a custom serializer that encrypts one versioned `AppDataSnapshot` using AndroidKeyStore AES-GCM.

### Storage

- Keep the DataStore file under `context.filesDir/datastore`.
- Keep `android:allowBackup="false"`.
- Exclude the data domain from cloud backup and device transfer.
- Do not write a plaintext cache, export, or temporary snapshot.
- Start at snapshot schema version 1.

### Key

- Alias: `materialvpn.snapshot.v1`.
- Algorithm: AES/GCM/NoPadding.
- Key size: 256 bits when the device supports it.
- Non-exportable AndroidKeyStore key.
- Fresh random 12-byte IV for every encryption.
- Bind envelope format version and snapshot schema version as associated data.

The key does not require per-use user authentication. The frontend has no authenticated background service, and settings/profile reads must work after device unlock without another prompt. Device lock screen security still protects app-private storage on typical devices.

### Envelope

Write a binary envelope containing magic `MVPN`, format version, schema version, IV, ciphertext length, ciphertext, and GCM tag. Bound reads to 64 MiB unless later device measurements justify a documented change.

### Mutation path

Use one mutex and one DataStore instance for all profile, subscription, selection, latency, and settings writes. Publish a new `StateFlow` value only after DataStore accepts the write. Network and ping work stay outside the mutex.

### Failure behavior

- No file means defaults.
- Authentication failure means `CORRUPT_DATA`.
- Missing or permanently invalidated key means `KEY_INVALIDATED`.
- Unknown future schema means `UNSUPPORTED_SCHEMA`.
- Other read/write failures mean `IO_ERROR`.
- Preserve ciphertext after a failure.

The repository must not silently replace unreadable data with an empty library.

## Consequences

### Benefits

- Profiles, subscription tokens, settings, and selections share one atomic persistence boundary.
- No SQLCipher native library enters the frontend build.
- DataStore handles atomic replacement and corruption recovery.
- The data layer can map DTOs without exposing storage types to the UI.

### Costs

- Each mutation rewrites the snapshot.
- Very large libraries need lazy lists and batched ping writes.
- Key loss can make the snapshot unreadable.
- Schema migration requires explicit converters.

The 5 MB subscription-body and 10,000-profile limits bound individual responses. The 64 MiB snapshot limit bounds total persisted size. A later encrypted Room migration remains possible if measurements show that snapshot rewrites are too expensive.

## Security limits

This design protects data at rest against casual file access and backup extraction. It does not protect against a rooted device, malware executing in the app process, memory inspection, or a user who exports secrets through the UI.

Release logs must exclude profile links, UUIDs, passwords, subscription URLs, response bodies, and plaintext snapshots.

## Verification

The acceptance tests in the [data contract](../contracts/data.md) and [test matrix](../test-matrix.md) cover round trips, IV freshness, tamper detection, key loss, schema rejection, plaintext leakage, and process recreation.
