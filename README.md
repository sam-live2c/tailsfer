# Tailsfer for Android

Tailsfer is an Android (Kotlin + Jetpack Compose) implementation of the Tailsfer secure remote and LAN file transfer protocol, rewritten from the original Rust workspace (`sam-live29/tailsfer`).

## Features Ported

- **Device Identity (`DeviceIdentity`)**: Generates and persists a 128-bit Device ID and 256-bit private key in `filesDir/.tailsfer/identity` (48-byte binary format), with copy, reveal toggle, and regeneration support.
- **Tailsfer Framing & Transfer Protocol (`TailsferProtocol`, `TransferOffer`, `TransferDecision`, `TransferSession`)**: Implements the binary frame format (`[type: 1][len: 4 BE][payload]`), path-traversal filename validation, `TransferOffer` serialization, `Accept`/`Reject` handshake, and `TransferSession` state machine.
- **TLS 1.3 Encrypted Node & Sender (`TailsferEngine`, `SelfSignedTls`)**:
  - **Receive Node**: Listens on `0.0.0.0:47691` with an ephemeral ECDSA P-256 self-signed certificate (`tailsfer.local`, ALPN `tailsfer/1`), supports **Manual** approval prompts and **Auto** receive policy, stages incoming bytes to `.tailsfer.part` temp files, and atomically finalizes received files.
  - **Send Client**: Picks files via Android's zero-permission Storage Access Framework (`OpenDocument`), transmits `TransferOffer`, waits for `Accept`/`Reject`, streams file bytes, and verifies the receiver's `Verified` BLAKE3-256 digest.
- **BLAKE3-256 Integrity (`Blake3`)**: Spec-compliant pure-Kotlin incremental BLAKE3 hasher verifying end-to-end transfer integrity.
- **Rendezvous Discovery Client & Embedded Server (`RendezvousClient`, `LocalRendezvousServer`)**: Implements the TCP line-based rendezvous protocol (`REGISTER`, `HEARTBEAT`, `LOOKUP`, `PING`) on port `47690` with automatic 20-second heartbeats and an optional built-in LAN rendezvous server with 60-second TTL pruning.
- **TLSFR001 Encrypted Vault (`TlsfrVault`, `Encryption`)**: Packs and unpacks `TLSFR001` containers using `ChaCha20-Poly1305` AEAD encryption and `Deflate` chunk compression.

## Architecture & Known Differences

- **Transport**: Uses TLS 1.3 over TCP (`SSLServerSocket` / `SSLSocket` with ALPN `tailsfer/1`) instead of QUIC (`quinn`), preserving the Tailsfer binary framing and handshake semantics on standard Android API 28+ sockets without native Rust/QUIC JNI binaries.
- **Compression in Vault**: `TlsfrVault` uses Android's built-in `Deflate` (`ChunkCompression.Deflate`) instead of native `zstd`, while preserving the `TLSFR001` header and per-chunk `ChaCha20-Poly1305` framing.
- **Relay & API Crates**: In the upstream Rust workspace, `tailsfer-relay` and `tailsfer-api` were print-only stubs and are omitted from the Android client.

## Building & Testing

```bash
gradle assembleDebug
gradle :app:testDebugUnitTest
```
