# Script pack transfer and sandbox security design

## Trust model

A resource-pack ID is a client-supplied label, not authentication. A script pack is accepted only when the server operator has approved the exact pair: resource-pack display name (Minecraft's user-facing resource name) and SHA-256 of the canonical manifest. The canonical manifest includes API version, pack ID, version, sorted script paths, byte lengths, and each script SHA-256.

The server independently verifies the manifest digest, each payload length and SHA-256, the exact declared file set, and all size/path limits. Changing a script changes its digest and therefore the approved manifest hash.

## Resource layout

```text
assets/mtr4_atc/scripts/manifest.json
assets/mtr4_atc/scripts/main.js
assets/mtr4_atc/scripts/vehicle-a.js
```

The manifest contains apiVersion, version, and a scripts array. Each descriptor contains a path relative to assets/mtr4_atc/, a lowercase SHA-256, and exact byte length. Every script must resolve from the same ResourcePack object as the manifest. The display name is a label, not a globally unique pack ID; the content hash is the security identity.

## Transfer and server acceptance

1. On client join, the mod looks for mtr4_atc:scripts/manifest.json in the selected resource manager.
2. The client sends the manifest and all declared scripts in one bounded upload packet. No local file path is sent to or opened by the server.
3. The server rejects malformed or oversized packets, applies a per-player upload cooldown, checks the exact pack ID + manifest digest against the operator allowlist, and verifies every declared payload.
4. Accepted payloads are copied into a server-owned, byte-bounded LRU cache keyed by manifest SHA-256. Client disconnect does not delete or replace cached content.
5. Operators approve/revoke exact hashes with /mtr4atc scriptpack approve and /mtr4atc scriptpack revoke. The allowlist is stored in config/mtr4-atc/approved-packs.json.
6. Revocation removes the corresponding cached pack. /mtr4atc reload reloads approvals and clears the cache.

Current hard limits: 16 KiB canonical manifest, 128 scripts, 32 KiB per script, 1 MiB per upload, 8 MiB server cache, and one upload per player per 30 seconds.

## JavaScript runtime status

The separate sandbox-poc module contains tests for GraalVM's UNTRUSTED policy on Oracle GraalVM for JDK 17. The main Fabric mod does not execute uploaded scripts. Accepted scripts are only validated and cached. The project CI uses Temurin 17, compiles the PoC tests, and deliberately skips runtime-specific execution unless explicitly enabled on the target GraalVM runtime.

Do not fall back to a normal GraalJS context, Rhino, or a hidden-globals-only approach. Do not run guest code on the Minecraft server tick or TSC simulation thread.

## Remaining security work

- Run the PoC on Oracle GraalVM JDK 17 and record the exact runtime build and license/redistribution decision.
- Add a bounded worker/process boundary and prove timeout recovery without blocking server/TSC threads.
- Add per-pack execution isolation and server-wide concurrency quotas.
- Integrate the verified cache with script execution only after the runtime gate passes.
- Add packet-level integration tests for disconnect, cooldown, concurrent upload, malformed lengths, and revocation races.