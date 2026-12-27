# MTR4-ATC User Guide (English)

## 1. Compatibility

| Component | Target |
|---|---|
| Minecraft | Java Edition 1.20.1 |
| MTR | MTR 4.0.5 Fabric (the repository's validation target) |
| Mod loader | Fabric Loader 0.16.0 or later |
| Fabric API | A release for Minecraft 1.20.1 |
| Java | 17 or later |

This build targets Fabric only. Forge/NeoForge and other Minecraft/MTR versions are not currently supported. MTR4-ATC is an alpha project. Test it in a backed-up development world before relying on any operational or signal-control behavior.

## 2. Download and install

1. Open [GitHub Actions](https://github.com/nestaida4096/MTR4-ATC/actions) and select the latest successful **Build and test** run.
2. Under **Artifacts** at the bottom of the run page, download `MTR4-ATC-fabric-mc1.20.1-<commit-sha>`.
3. Extract the ZIP and locate the production `.jar`.
4. Install that JAR in the Minecraft `mods` folder alongside Fabric Loader, Fabric API, and the compatible MTR 4.0.5 Fabric release. Install the mod on both the dedicated server and connecting clients.
5. Run Minecraft with Java 17.

Artifacts are uploaded only after a successful build and expire after 30 days. Use the production JAR in the artifact, not a sources or development JAR.

## 3. Rail-graph workflow (recommended)

You normally do not need to place section markers or transponder blocks manually.

1. Press `O` in the world to open the TSC rail graph map.
2. Click connected rails to select one section. Right-drag pans; the wheel or touchpad scroll gesture zooms. **Fit to network** uses the full graph bounds. Large networks show a bounded overview sample; zooming or panning fetches detailed pages. End nodes, branch nodes and existing section boundaries are shown.
3. Select **Preview** to validate connectivity, boundaries, overlap, and generated entry triggers and directions on the server.
4. Select **Apply preview** only while the displayed preview still matches the current graph revision and rail selection. Panning, zooming or a graph revision change invalidates the preview and requires a new check. The server generates the internal section ID.
5. A direction-filtered virtual transponder is generated on each external approach rail at the section boundary. Branches receive separate triggers for each approach rail; reverse-direction crossings are ignored.
6. Open **Section management** to rename, enable/disable, duplicate, delete, merge, edit or split saved sections. Merge first opens a map preview of the merged rails and generated directional entries; confirm there before applying. Duplicates start disabled. The server revalidates connectivity and overlap for edits, splits, merges and activation.
7. Routes are generated automatically from enabled block connectivity. Linear blocks are followed in travel order; every outgoing branch creates a separate alternative (two exits produce two routes, N exits produce N). Entry triggers, route IDs and conflicts are assigned by the server. **Route management** monitors generated paths, branch choices and conflicts, and allows operators to disable/enable or display a route on the map.

Section edit/split/merge/delete is rejected while a section is occupied or reserved, or while a saved route references it. Edit or remove the referencing route first. A section with missing graph edges is unavailable and cannot be reserved.

The map uses TSC rail data and sampled RailMath curves. It never force-loads Minecraft chunks. Panning and zooming request pages around the viewport; each page is limited to a 4096-block radius and 4096 rails.

## 4. Blocks

The mod also registers two blocks for the compatibility/manual workflow:

- `mtr4_atc:track_section`: a marker used for track-section occupancy detection.
- `mtr4_atc:transponder`: a wayside transponder that detects a passing consist and sends an integer signal.

If the blocks are not visible in the creative inventory, an operator can obtain them with:

```mcfunction
/give @s mtr4_atc:track_section
/give @s mtr4_atc:transponder
```

Block placement is performed in-world. Route and marker configuration is handled through the operator GUI; server-side changes require operator permission.

## 5. Legacy block-marker workflow

Use the rail-graph workflow for normal configuration. The `mtr4_atc:track_section` and `mtr4_atc:transponder` blocks remain only for compatibility with existing worlds and migration. New graph sections and routes do not require these blocks to be placed.

Legacy markers are read only from already-loaded chunks. Unloaded markers are unavailable; the mod never force-loads their chunks.

To obtain the blocks:

```mcfunction
/give @s mtr4_atc:track_section
/give @s mtr4_atc:transponder
```

## 6. Automatically generated route monitoring

Operators do not assemble routes manually. When enabled block sections are saved, the server derives route candidates from TSC rail-node connectivity and section boundaries.

- Connected sections are followed in travel order and combined into directional route candidates.
- Each outgoing branch is expanded into a separate alternative. A two-way branch produces two routes; an N-way branch produces N routes. Further downstream branches are expanded as well.
- Route IDs are deterministic from dimension and topology. Operators never type internal IDs.
- Direction-specific virtual entry transponders are assigned automatically. Each alternative from a shared approach receives its own trigger ID.
- Routes sharing protected sections or physical approach resources are automatically marked as conflicting. Alternatives from the same physical entry start disabled; enable exactly one alternative to prevent overlapping triggers from attempting to reserve different branches. Switching is blocked while any sibling alternative holds a reservation.
- Place branch points at block boundaries. If a branch is embedded inside one block, the planner refuses to guess a path and fails closed until the block is split at that branch. Missing, stale or inconsistent graph data also prevents activation.

The **Route management** screen is a monitor for generated routes. It shows meaningful block labels, travel order, route readiness and conflict counts. The **All routes** view overlays every candidate. Selecting one route shows its ordered path, direction arrows along the blocks, entry trigger and conflicting sections. Operators can enable or disable a route while it is not reserved. Raw route topology is not manually authored.

To change a route, edit the block sections on the map. Route candidates and conflict groups are recomputed when topology changes. If a change affects a route that still holds a reservation, its affected section remains unavailable until the reservation is released.

## 7. Vehicle signal profiles

Vehicle control profiles are server-owned JSON files. Executable code is never loaded from client resource packs.

File layout:

```text
config/
  mtr4-atc/
    vehicles.json
    scripts/
      metro.json
    routes.json
```

Example `vehicles.json`:

```json
{
  "apiVersion": 1,
  "vehicles": {
    "example:metro_cab": "metro.json"
  }
}
```

Example `scripts/metro.json`:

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

- Each key in `vehicles` must exactly match a vehicle ID declared by the MTR resource pack.
- Each value is a JSON filename under `scripts/`. Paths escaping that directory are rejected.
- Keys under `signals` are signed integer signal values represented as strings.
- `powerLevel` and `speedTarget` are optional. Only supplied fields are changed.
- The selected vehicle ID is taken from the leading car in the consist's current travel direction.
- API v1 limits the manifest to 256 vehicles, each profile to 256 signal entries, and each JSON file to 64 KiB.
- Invalid configuration disables the profile set. Check the server log and correct the JSON.

After editing profiles, run this command on the server:

```mcfunction
/mtr4atc reload
```

This is not a general-purpose JavaScript engine. API v1 is a constrained JSON mapping from integer signals to MTR power-level and target-speed settings.

## 8. Troubleshooting

- **Unknown block ID:** Check that the mod JAR is installed on both server and client and that Fabric Loader, Fabric API, and MTR versions match the target.
- **Route always returns STOP:** Check protected-section occupancy, conflicting route reservations, marker chunk loading, out-of-service state, and spelling/case of IDs.
- **Crossing does not change vehicle control:** Check the transponder-to-route binding, leading-car resource ID, manifest filename, integer signal key, and JSON syntax.
- **Profiles do not load:** Look for `Vehicle script load failed` in the server log. Fix the API version, JSON, file size, or path, then run `/mtr4atc reload`.
- **No artifact is shown:** Confirm that the Actions run succeeded. Artifacts are created only for successful builds and expire after 30 days.

## 9. Validation scope and safety

GitHub Actions runs common unit tests, the Fabric build, and MTR/TSC binary inspection. CI does not start a Minecraft server. MTR simulation behavior, chunk lifecycle behavior, and actual vehicle-control responses still require separate testing in a backed-up development environment.


## Public client API: query the latest signal state

Client-side integrations such as cab displays can query the latest server-accepted signal integer by MTR runtime train/consist ID:

```java
import dev.nestaida.mtr4atc.fabric.client.api.VehicleSignalStateApi;

VehicleSignalStateApi.requestLatestSignalState(trainId, result -> {
    if (result.status() == VehicleSignalStateApi.Status.AVAILABLE) {
        int signalValue = result.value(); // signed 32-bit integer; zero and negatives are valid
    } else {
        // Handle NOT_YET_AVAILABLE / STALE / UNKNOWN_TRAIN / RATE_LIMITED, etc.
    }
});
```

- The method returns a request ID, or `-1` when disconnected or the bounded pending queue is full.
- The callback runs on the client thread; the API never blocks waiting for the server.
- Read `value()` only when status is `AVAILABLE`. Status is separate from the integer so every signed 32-bit value remains usable.
- Queries are scoped to the player's current dimension. Only currently tracked trains are returned; requests are rate-limited to 12 per player per second.
- The value is the latest signal command accepted by the server. Old values become `STALE`; unknown trains return `UNKNOWN_TRAIN`; trains without a signal update return `NOT_YET_AVAILABLE`.
