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
7. Open **Route management** to select virtual transponders and sections. The route preview overlays the protected section, look-ahead section and selected entry direction on the map.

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

## 6. Configure routes in the GUI

Route creation, editing and deletion are managed through the ATC screen. Normal operation does not require configuration commands or manual edits to `routes.json`.

1. Select **New**.
2. Choose the required transponder from the **Transponder** selector.
3. Select one or more sections in **Route sections**.
4. Choose the **Protected section**. It must be included in the route.
5. Optionally choose a **Look-ahead section** outside the route.
6. Optionally check existing conflicting routes, then select **Save**.

The server generates the internal route ID and preserves it when the route is edited. Operators do not enter route IDs, section IDs, transponder IDs, coordinates, CSV lists or raw signal integers.

Default aspect values are STOP=`0`, CAUTION=`1`, and PROCEED=`2`. On save, the server checks operator permission, virtual transponder availability, graph-section availability, protected/look-ahead membership, duplicate transponder bindings and conflicting route references. A route that currently holds a reservation cannot be edited or deleted; wait until its reservation is released.

Select an existing route from the top selector to edit it. **Duplicate** creates a draft copy; choose a different transponder before saving it. **Preview** opens the map with the selected sections, protected/look-ahead sections and entry direction highlighted, and **Enable/Disable** changes its operating state. The list distinguishes ready, waiting for unavailable graph data, and disabled routes. **Section management** provides rename, enable/disable, duplicate, edit, split, merge and delete. A duplicate starts disabled and can be enabled only after its edge set is edited to avoid overlap. Section edits, splits, merges and deletion are rejected while the section is occupied/reserved or referenced by a saved route. **Preview** opens the map with the selected route, protected/look-ahead sections and conflicting route sections highlighted, plus the selected direction-filtered entry transponder. A route with an active reservation cannot be edited, disabled or deleted. Only available graph sections and virtual transponders in the active dimension are shown.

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
