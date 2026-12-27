# MTR4-ATC User Guide

## Compatibility

- Minecraft Java Edition 1.20.1
- MTR 4.0.5 Fabric
- Fabric Loader 0.16.0+ and a Fabric API release for Minecraft 1.20.1
- Java 17+

The current validation target is Fabric only. Forge/NeoForge and other Minecraft/MTR versions are not guaranteed. This is an alpha project; test in a backed-up world.

## Install

1. Open [GitHub Actions](https://github.com/nestaida4096/MTR4-ATC/actions) and select the latest successful **Build and test** run.
2. Download `MTR4-ATC-fabric-mc1.20.1-<commit-sha>` under **Artifacts** and extract it.
3. Put the production JAR in the `mods` folder on both the server and connecting clients, alongside Fabric Loader, Fabric API, and MTR 4.0.5.
4. Run with Java 17.

Artifacts are created only for successful builds and expire after 30 days. CI does not launch a Minecraft client or server.

## Place and configure a transponder

The block ID is `mtr4_atc:transponder`. Place it manually directly beneath any point on an MTR rail, including between rail nodes. The player who places it becomes its owner.

- The owner aims at the MTR rail curve and right-clicks with the transponder brush. Points between rail nodes are selectable; the terminal directly below the selected curve point is configured.
- Saves are validated on the server. Brush edits from non-owners are rejected.
- Commands require permission level 2 (operator).
- Brush selection uses the client-side MTR `Rail`/`RailMath` curve data and the player's look ray. Place the terminal directly below the point on that curve you intend to configure.
- Legacy terminals without an owner UUID cannot be edited with the brush; use an operator command.

### Static mode

On a valid consist crossing, send the configured signed 32-bit integer exactly. No distance search is performed.

```mcfunction
/mtr4atc terminal <x> <y> <z> static <int32>
```

Example:

```mcfunction
/mtr4atc terminal 100 64 200 static -123
```

### Dynamic mode

The adapter reads TSC's two occupancy snapshots and measures the nearest occupied interval within the current consist's MTR path and configured search horizon. It selects an integer from the configured distance bands.

```mcfunction
/mtr4atc terminal <x> <y> <z> dynamic <clearInt32> <unknownSafeInt32> <maxDistance:value,...>
```

Example:

```mcfunction
/mtr4atc terminal 100 64 200 dynamic 0 -1 100:10,300:20,600:30
```

- `clearInt32`: value used when no occupied interval is found within the valid search horizon.
- `unknownSafeInt32`: fail-safe value when route or occupancy data is unavailable.
- `maxDistance:value`: distance upper bound and signal integer. Up to 32 bands are accepted.
- Bands are evaluated in ascending distance order. The greatest configured threshold determines the TSC search horizon.
- The adapter uses TSC's two occupancy snapshots and the consist's own path segments. This TSC API does not expose the occupying consist ID, its direction, or signal-reservation state; the reported value is therefore the nearest occupied interval on the same physical path, not an exact leading-train distance. Opposing occupancy is conservatively treated as an obstruction.
- Missing snapshots, gaps in path coverage, or an inability to inspect the full search horizon return `unknownSafeInt32`. `clearInt32` is used only when the complete configured horizon was inspected and no occupied interval was found.

Terminal configuration is stored in its block entity. Only loaded chunks are registered; the mod never force-loads chunks to detect transponders.

## Vehicle signal profiles

The current implementation is not arbitrary JavaScript. It is a limited server-side JSON mapping from received integers to vehicle control values. Client resource-pack script transfer and execution are not implemented.

Files:

```text
config/mtr4-atc/
  vehicles.json
  scripts/
    metro.json
```

`vehicles.json`:

```json
{
  "apiVersion": 1,
  "vehicles": {
    "example:metro_cab": "metro.json"
  }
}
```

`scripts/metro.json`:

```json
{
  "apiVersion": 1,
  "signals": {
    "-1": { "powerLevel": 0, "speedTarget": 0.0 },
    "10": { "powerLevel": 4, "speedTarget": 60.0 },
    "20": { "powerLevel": 2, "speedTarget": 25.0 }
  }
}
```

- Keys in `vehicles` must exactly match vehicle IDs declared by MTR resource packs.
- Values are JSON filenames under `scripts/`; paths escaping that directory are rejected.
- Keys in `signals` are signed 32-bit integers encoded as strings.
- `powerLevel` and `speedTarget` are optional. `speedTarget` is a maximum speed in km/h (e.g. `60.0` = 60 km/h), converted internally to MTR's m/ms. A known signal action without `speedTarget` clears the ATC cap; an unknown signal key leaves the previous state unchanged. The cap is enforced after each MTR simulation step and only clamps when MTR's own speed is higher.

For legacy values expressed in metres per game tick at 20 ticks/second, convert to km/h by multiplying by 72 (for example, `0.347222...` becomes `25.0`).
- Current limits: 64 KiB manifest, 256 vehicles, 64 KiB and 256 signals per profile.
- An invalid file disables the complete profile set.

Reload after editing:

```mcfunction
/mtr4atc reload
```

This JSON mapper is not a sandboxed JavaScript engine. Do not treat it as a facility for running untrusted scripts.

## Resource-pack script transfer

On client join, the mod offers assets/mtr4_atc/scripts/manifest.json and the declared scripts from the same selected resource pack to the server. The server accepts only an operator-approved exact (Minecraft resource-pack display name, canonical manifest SHA-256) pair and independently verifies file sizes, per-file SHA-256 values, and the exact declared payload set. The display name is not a globally unique ID or authentication. The client also verifies that all files came from the same ResourcePack object; the content hash is the security identity.

Operators can approve or revoke a manifest hash reported in the client log:

```mcfunction
/mtr4atc scriptpack approve <packId> <manifestSha256>
/mtr4atc scriptpack revoke <packId> <manifestSha256>
```

Approvals are stored in config/mtr4-atc/approved-packs.json. Accepted files are copied into a server-owned SHA-256-keyed LRU cache and survive player disconnect. Limits: 16 KiB manifest, 128 files, 32 KiB per file, 1 MiB per upload, 8 MiB server cache, and one upload per player per 30 seconds.

Transfer, approval, validation, and caching are implemented. Uploaded JavaScript is not executed yet. Execution remains disabled until the sandbox runtime is verified on its target runtime and a bounded worker is implemented.

## Public client API

Other client mods can asynchronously request the latest server-accepted signal integer for an MTR runtime consist ID (`long`).

```java
VehicleSignalStateApi.requestLatestSignalState(trainId, result -> {
    if (result.status() == VehicleSignalStateApi.Status.AVAILABLE) {
        int signalValue = result.value();
    }
});
```

- Read `value()` only when status is `AVAILABLE`; every signed 32-bit value is valid.
- Other statuses: `NOT_YET_AVAILABLE`, `STALE`, `UNKNOWN_TRAIN`, `RATE_LIMITED`, and `PROTOCOL_ERROR`.
- The callback runs on the client thread; the API does not block.
- Queries are scoped to the player's current dimension. The server rate limit is 12 requests per player per second.
- At most 256 requests may be pending. The method returns request ID `-1` when disconnected or full.

## Validation and remaining work

Actions #412 passed shared tests, the no-forced-chunk-load check, the Fabric 1.20.1 build, exact MTR/TSC binary inspection, and production JAR artifact upload. This is not a live-world acceptance test.

Remaining work:
- Validate dynamic distance direction, branches, and boundary cases in a real test world.
- Exact same-direction leading-consist distance remains unsupported unless TSC exposes the occupying consist ID, direction, and signal-reservation state.
- Select an isolated JavaScript runtime with enforceable resource limits for untrusted scripts.
- Complete the resource-pack transfer lifecycle: server acknowledgement, retry/resubmission after reload, revocation behavior, and integration tests. Approval, hash verification, and bounded server-side caching are implemented; uploaded scripts are not executed.

The active runtime is centered on manually placed terminals and uses MTR/TSC as the authority for vehicle/path observations. CI does not launch Minecraft.


### Select between rail nodes

The picker searches MTR's continuous `Rail`/`RailMath` curves against the player's look ray, so you do not need to aim at a node block. Place the terminal directly below the desired point on the curve, then aim at that rail point with the brush and right-click. The screen displays the selected coordinates. The server returns an explicit save result, and reopening the screen reloads the stored mode and settings.
