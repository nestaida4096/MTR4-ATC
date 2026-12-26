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

## 3. Blocks

The mod registers two blocks:

- `mtr4_atc:track_section`: a marker used for track-section occupancy detection.
- `mtr4_atc:transponder`: a wayside transponder that detects a passing consist and sends an integer signal.

If the blocks are not visible in the creative inventory, an operator can obtain them with:

```mcfunction
/give @s mtr4_atc:track_section
/give @s mtr4_atc:transponder
```

All configuration commands require permission level 2 (operator). Coordinates are block coordinates.

## 4. Configure track sections

Place track-section markers where occupancy should be detected, then assign a section ID:

```mcfunction
/mtr4atc section <x> <y> <z> <sectionId>
```

Example:

```mcfunction
/mtr4atc section 0 64 0 A
/mtr4atc section 16 64 0 B
/mtr4atc section 32 64 0 C
```

- Multiple markers may share one section ID. Their detection volumes are combined into one logical section.
- Occupancy uses the tracked bogie positions of the consist.
- If a marker's chunk is unloaded, its section is treated as unavailable (fail-safe). The mod does not force-load chunks.
- IDs are case-sensitive.

## 5. Configure a transponder

Place a transponder and assign its ID and fallback integer:

```mcfunction
/mtr4atc transponder <x> <y> <z> <transponderId> <fallbackInt32>
```

Example:

```mcfunction
/mtr4atc transponder 0 65 0 tp-east 0
```

The integer is a signed 32-bit value (-2147483648 through 2147483647). Keep transponder IDs unique within a dimension.

The legacy command below is also available. It changes the fallback integer while preserving the transponder's current ID:

```mcfunction
/mtr4atc signal <x> <y> <z> <fallbackInt32>
```

When a transponder has no configured route, its fallback integer is sent to the consist.

## 6. Configure routes and wayside aspects

Routes are never inferred from nearby blocks. An operator explicitly defines section IDs and conflicting route IDs:

```mcfunction
/mtr4atc route <routeId> <transponderId> <protectedSection> <nextSection|-> <sectionsCsv> <conflictsCsv|-> <stopInt> <cautionInt> <proceedInt>
```

Example:

```mcfunction
/mtr4atc route east tp-east A C A,B - -1 2 3
```

Arguments:

| Argument | Meaning |
|---|---|
| `routeId` | Unique route ID |
| `transponderId` | Transponder ID that activates this route |
| `protectedSection` | Section protected by the signal; must be in the route |
| `nextSection` | Look-ahead section outside the route, or `-` |
| `sectionsCsv` | Comma-separated section IDs reserved by this route |
| `conflictsCsv` | Comma-separated IDs of conflicting routes, or `-` |
| `stopInt` | Integer sent for STOP |
| `cautionInt` | Integer sent for CAUTION |
| `proceedInt` | Integer sent for PROCEED |

Do not put spaces in CSV lists. IDs are case-sensitive. The conflict list contains **route IDs**, not section IDs.

In the example, crossing transponder `tp-east` attempts to reserve sections `A,B` for route `east`, protects section `A`, and checks section `C` as the look-ahead section. No conflicting route is declared.

Behavior:

- If reservation fails, the protected section is occupied, or a required section is unavailable/out of service, the STOP integer is sent.
- If the look-ahead section is occupied or reserved, the CAUTION integer is sent.
- Otherwise, a successfully reserved route sends the PROCEED integer.
- A missing aspect mapping resolves to the fail-safe integer `0`.
- After the consist enters the route, its reservation is released once the complete tracked bogie footprint has left all route sections.

Route definitions are saved in `config/mtr4-atc/routes.json` and loaded at server startup. A route that references markers in unloaded chunks remains pending; those sections stay unavailable until the required markers are loaded. To replace an existing route or transponder binding, edit `routes.json` and restart the server. The file is limited to 256 KiB and 256 routes.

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
