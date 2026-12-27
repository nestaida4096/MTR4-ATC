# MTR4-ATC

A server-authoritative ATC / transponder addon for the Minecraft Transit Railway 4 fork.

## User guides / 使用说明 / 使用指南

- [日本語：使い方](docs/使用方法.ja.md)
- [English: User Guide](docs/usage.en.md)
- [简体中文：使用说明](docs/使用说明.zh-CN.md)

For installation, track-section and transponder setup, route configuration, vehicle signal profiles, troubleshooting, and downloadable build artifacts, see the guide for your language.

## Current operator workflow

The normal configuration path is graph-first: press `O` to open the TSC rail map, select connected rail edges, preview generated direction-filtered virtual entry transponders, and save enabled block sections. The server automatically builds directional route candidates from section adjacency and rail-node topology. Every outgoing branch becomes a distinct alternative; route IDs, entry triggers, and conflict groups are generated from topology. The route screen monitors these candidates and supports enable/disable, an all-routes map overlay with direction arrows, and per-route inspection; operators do not manually assemble routes. The map and section manager support rename, enable/disable, duplicate, edit, split, merge and delete. Legacy physical marker blocks remain only for compatibility and migration.

The graph adapter reads TSC's in-memory rail collection and sampled RailMath geometry. Map browsing, graph editing, occupancy evaluation and virtual transponder handling do not request or force-load Minecraft chunks. Missing graph geometry and stale vehicle telemetry fail closed.

## Repository policy

- The only development branch is main.
- Do not create feature branches.
- Validation baseline: MTR 4.0.5 Fabric / Minecraft 1.20.1. Other loaders and Minecraft/MTR versions remain in the multi-loader/multi-version compatibility plan.
- The addon is developed separately and must not require users to modify the MTR jar.

## Goal

A wayside transponder block transmits an integer signal to a passing MTR vehicle. The server resolves the vehicle's resource-pack vehicle ID to a server-installed script, then invokes that script with a server-side context. The ground system owns all ATC and block-control logic. The vehicle-side server script only interprets the received integer and applies the vehicle-specific response.

The intended operating model resembles the block-occupancy and signal-control architecture of RealTrainMod, while respecting MTR4's vehicle/consist model.

## Initial architecture

1. **Wayside transponder**: a block entity stores its channel/identifier and signed 32-bit integer payload. It does not execute ATC logic.
2. **Server-side detection**: the server detects a vehicle crossing / entering the configured detection area. Client packets must not be authoritative for signal delivery.
3. **Vehicle identity**: resolve the MTR4 resource vehicle ID (the ID declared in the resource pack), separately from the runtime vehicle-instance ID.
4. **Script registry**: resolve the resource vehicle ID to a script installed on the server. Scripts are never downloaded from a client resource pack.
5. **Script runtime**: invoke a bounded server-side scripting API with a vehicle instance context, signal value, transponder ID and tick information. Do not expose mutable ground-world or interlocking state to vehicle scripts.
6. **ATC state**: persist runtime state per world and runtime vehicle instance; do not key mutable state only by the resource vehicle ID because multiple vehicles can share the same resource definition.
7. **Diagnostics**: log script load failures, unresolved vehicle IDs, delivery events and script exceptions with enough context to diagnose server issues.

## Server script layout (proposed)

Scripts live under the server's config/mtr4-atc/scripts/ directory. An addon-owned manifest maps the exact vehicle ID loaded by MTR's resource pack to a server-side script path:

~~~json
{
  "vehicles": {
    "cst_sp1900_cab_1": "scripts/sp1900_cab.js",
    "cst_sp1900_trailer": "scripts/sp1900_trailer.js"
  }
}
~~~

~~~text
config/
  mtr4-atc/
    vehicles.json
    scripts/
      sp1900_cab.js
      sp1900_trailer.js
~~~

The resource pack remains responsible for declaring the vehicle ID. The server owns the executable script. The exact script API and reload semantics will be versioned and documented before it is treated as stable.

## Important MTR4 integration constraints

- MTR4 4.x models a train as a consist of vehicle cars; it is not safe to assume the old MTR3 one-train/one-type model.
- MTR4 already has train sensors, but the inspected implementation detects them in the client-side vehicle simulation and sends a packet to the server to activate a block. That is not sufficient as the authority for ATC signal delivery.
- The inspected MTR4 vehicle resource schema does not declare a scriptId property. Do not inject arbitrary script fields into mtr_custom_resources.json or patch MTR's resource schema as the initial design. Use an addon-owned server-side ID-to-script registry unless later source-level integration proves a better supported extension point.
- Server-side access to the live MTR simulation and consist identity is a Phase 0 research gate. Do not implement a client-side approximation and call it server-authoritative.

## Initial milestones

### Phase 0 — API and compatibility validation
- Confirm the target MTR4 revision and loader(s).
- Identify the authoritative server-side vehicle/consist lifecycle, position, direction and resource vehicle IDs.
- Identify safe server tick hooks and chunk-unload behavior.
- Verify whether MTR's simulation core exposes the necessary data without reflection or fragile mixins.
- Decide whether the script is selected by leading cab car, any matching car, or an explicit consist policy.

### Phase 1 — Minimal transponder and integer delivery
- Register the transponder block and block entity.
- Persist its configuration and expose a server-authoritative signal update path.
- Detect crossings on the server with per-vehicle edge/debounce tracking.
- Deliver a signed 32-bit integer to a test receiver and record diagnostics.

### Phase 2 — Server scripts
- Add server-only script loading and ID resolution.
- Define a narrow, versioned script API and execution limits.
- Add reload, error isolation, state persistence and example scripts.

### Phase 3 — ATC / block system
- Add occupancy and block reservation primitives.
- Add signal aspects and configurable braking/target-speed data contracts.
- Keep occupancy, route reservation, interlocking and wayside signal decisions entirely in the ground-side Java runtime. Vehicle scripts interpret the received integer and apply vehicle-specific control responses only.

### Phase 4 — Validation and release
- Unit tests for signal delivery, duplicate suppression, vehicle identity and persistence.
- Dedicated-server integration tests.
- Fabric/Forge compatibility tests if both loaders remain in scope.
- Document installation, server script authoring and migration compatibility.

## Non-goals for the first prototype

- Replacing MTR4's train movement / pathfinding implementation.
- Treating a client-side sensor callback as an authoritative event.
- Executing scripts supplied by an untrusted client resource pack.
- Assuming every carriage in a consist should independently execute the same ATC controller.


## Phase 0 source investigation (2026-12-26)

The previously inspected fork source metadata identifies MTR 4.0.5 / Minecraft 1.20.4 and TSC 0.0.1. The selected validation target is now the separately published MTR 4.0.5 Fabric build for Minecraft 1.20.1; compatibility with its embedded TSC must be checked independently. The source-level inspection of TSC establishes a promising integration path:

- TSC owns a Simulator per dimension and advances it on its simulation thread when threaded simulation is enabled.
- Simulator inherits the public sidings collection from Data.
- In the inspected TSC 0.0.1 source snapshot, Siding's vehicle set is private and there is no public `iterateVehicles(Consumer<Vehicle>)` method. Do not rely on that iterator.
- Each TSC Vehicle has a runtime instance ID, `getHeadPositionAndTiltAngle()`, and `vehicleExtraData.immutableVehicleCars`; each VehicleCar exposes its resource-pack ID via `getVehicleId()`.
- `Vehicle.simulate(...)` is the proposed per-vehicle lifecycle hook; client-side instances must be skipped.
- `Simulator.run(Runnable)` is the supported way to marshal work onto the simulation thread. Minecraft world/block access must remain on the logical server thread.

**Proposed detection pipeline:** hook the tail of `Vehicle.simulate(...)`, copy immutable vehicle snapshots, publish them to a concurrent hand-off, then perform transponder lookup and script invocation on the Minecraft server thread. The exact method descriptors and bytecode compatibility must be confirmed against the resolved 1.20.1 binary before implementing the production adapter.

MTR's Init.main and TSC Main.simulators are private. Avoid depending on those fields if a tick hook directly on TSC Simulator is viable. This remains a prototype integration point, not a stable public addon API.

### Vehicle-to-script selection

MTR4's TSC Vehicle represents a complete running consist, while its immutableVehicleCars contains the individual resource vehicle IDs. The runtime ID identifies the active consist instance. Phase 0 must settle a deterministic policy for mixed consists. Initial recommendation: select the script from the leading car in the consist's current travel direction, but expose all car IDs and indexes to the script context. This prevents every trailer from independently starting a duplicate ATC controller.

## Development status

Initial implementation has started. The current prototype contains a shared Java domain module for integer signals and ground-owned block-section/interlocking state, plus a Fabric 1.20.1 adapter registering a persistent transponder block and an operator command to configure its integer payload. MTR vehicle detection, signal dispatch and server scripting remain subsequent integration milestones.

## Confirmed system boundary and compatibility strategy

### Multi-loader / multi-version

This project is to be built as a multi-loader and multi-version codebase, not as a one-off build for the currently inspected MTR fork.

- Keep ATC domain logic, integer signal definitions, script contracts, persistence formats and tests in loader-independent common modules.
- Put Minecraft block registration, block entities, networking, lifecycle hooks and MTR/TSC adapters behind loader/version-specific modules.
- Maintain an explicit compatibility matrix. Each target combination must compile and pass its adapter/integration tests against the matching MTR4 API; do not assume that a source-compatible MTR release guarantees binary compatibility.
- Use version-specific source sets or adapter modules where APIs differ. Avoid scattering Minecraft/MTR version checks through common ATC logic.
- The selected validation baseline is MTR 4.0.5 Fabric / Minecraft 1.20.1. The earlier 1.20.4 source inspection is reference material only; TSC signatures and dependency versions must be revalidated against the 1.20.1 artifact. This baseline is not the permanent compatibility limit.

### Ground-side ATC is authoritative and complete

All railway-side logic is executed and owned by the ground system:

- Track section / block occupancy detection and release.
- Block reservation, route conflict checks and interlocking.
- Wayside signal aspect calculation.
- Transponder placement, detection range, direction and transmission timing.
- Selection and transmission of the integer signal for the approaching vehicle.

The ground system must not depend on a vehicle script to calculate occupancy, reserve blocks, decide signal aspects or enforce interlocking. Those are ground-side responsibilities.

### Vehicle-side signal interpretation

The vehicle receives the integer signal and interprets it in its own server-side vehicle script. The vehicle script owns the vehicle-specific response, such as mapping signal codes to target speed, permitted movement, warning, traction inhibit or braking behavior.

The runtime contract is therefore deliberately small:

1. Ground side detects the vehicle and determines the current wayside signal.
2. Ground side transmits a signed 32-bit integer signal to that vehicle instance.
3. The server dispatches the received value to the script selected by the vehicle's resource-pack vehicle ID.
4. The vehicle script interprets the integer and updates that vehicle's control state through a constrained API.
5. The vehicle script does not query or mutate ground-side block/interlocking state directly. Any required information must be encoded in the transmitted signal or in a separately versioned, explicitly permitted vehicle context.

The same integer value may have different meanings for different vehicle families; therefore signal-code interpretation belongs to the vehicle script, while the ground side selects the code according to its own configured wayside system. A future shared signal-code profile may be provided as an optional convention, not as a hard-coded assumption.

### Script identity and consists

The server manifest maps exact resource-pack vehicle IDs to server-installed scripts. Runtime consist identity is used to distinguish simultaneously running instances, while resource vehicle IDs select the vehicle-specific interpreter. The consist-to-controller policy must be explicit and deterministic for mixed consists; it must not cause every carriage to run duplicate control logic. The initial candidate remains leading vehicle in the current direction of travel, with all car IDs and indexes exposed read-only to the selected script.

### Updated acceptance criteria

- Ground-side occupancy, block reservation, route interlocking and signal-aspect decisions are authoritative and complete without vehicle scripts.
- The ground side sends an integer signal; the vehicle-side server script interprets it and determines the vehicle-specific response.
- No client-side script or client packet can authoritatively create, alter or acknowledge ATC state.
- Common logic is separated from loader/version adapters, and every declared compatibility target has independent build and integration validation.

## Current implementation snapshot

**Validation target:** MTR 4.0.5 Fabric / Minecraft 1.20.1 (Java 17). The published Fabric 4.0.5 + 1.20.1 release is the test dependency; the earlier 1.20.4 source checkout is not treated as evidence of 1.20.1 compatibility.

Implemented on `main`:
- Gradle multi-project skeleton with a loader-independent `common` module and a Fabric adapter module.
- Shared signed 32-bit signal value model.
- Ground-owned block-section state model and synchronized reservation/release primitive.
- Ground-side wayside signal output model; the output is opaque and is not interpreted by common code.
- Fabric transponder block and persistent block entity storing transponder ID and integer payload.
- GUI-first operator configuration with server-generated marker and route IDs; manual route/marker configuration commands are not registered.
- Initial unit tests for reservations, occupancy, out-of-service handling and opaque integer output.
- GitHub Actions workflow for shared tests and Fabric build.

Not yet implemented or validated:
- Live MTR4 vehicle detection and consist-to-car identity extraction on the server.
- Crossing detection and delivery of the integer to a running vehicle instance.
- Vehicle-ID-to-server-script manifest and script runtime.
- Complete route topology, conflict/interlocking configuration and signal aspects.
- Dedicated-server runtime test against the exact MTR 4.0.5 Fabric 1.20.1 artifact.
- Additional loader/version adapters. Fabric 1.20.1 is the first validation adapter, not the only planned target.

Do not treat the current prototype as a usable ATC installation yet. It is the first compilable implementation layer; the next milestone is to make the ground model and transponder operate against authoritative MTR4 server vehicle snapshots.


## Exact MTR/TSC dependency investigation (2026-12-26)

The upstream MTR source at commit 739dba44 declares the shaded dependency org.mtr:Transport-Simulation-Core:0.0.1. That checkout defaults to Minecraft 1.20.4, while the separately published Fabric 1.20.1 artifact is the selected runtime target. This identifies the dependency coordinate but does not yet prove that its 1.20.1 binary exposes the same APIs as the source checkout.

The current public TSC master has moved to Java 21, so it is not a valid substitute for the older 0.0.1 dependency used by the MTR 4.0.5 build. Do not implement a vehicle adapter from current-master signatures. The next source-validation step is to obtain and inspect the exact 0.0.1 source/binary artifact, then verify Simulator, Siding, Vehicle and VehicleCar signatures before writing the hook.


## TSC API investigation (2026-12-26)

A source-level investigation of the TSC repository's version-0.0.1 snapshot identified a promising server-side hook: Mixin the tail of `Vehicle.simulate(...)`, skip instances whose private `isClientside` flag is true, and copy immutable vehicle/consist identity and position data. `Siding` stores its vehicle set privately and does not expose the assumed `iterateVehicles(Consumer<Vehicle>)` method in that source snapshot. `Simulator.run(Runnable)` is available for mutations on the TSC simulation thread.

The exact Modrinth 1.20.1 artifact and resolved TSC jar still require bytecode/API verification. The public TSC 0.0.1 source snapshot uses a Java 21 toolchain, while the inspected MTR build helper selects Java 17 for MC 1.20.1. Do not claim Java 17 compatibility until the actual dependency class-file version is checked. See [docs/tsc-api-investigation.md](docs/tsc-api-investigation.md).


## Current implementation and operator configuration

The current Fabric 1.20.1 adapter includes server-side vehicle snapshots, bogie-based section occupancy, explicit ground route reservations, transponder-triggered wayside aspect selection, signed integer dispatch, and bounded JSON vehicle profiles. Track adjacency is not guessed: operators define routes explicitly with section IDs and conflict IDs. See [ground route configuration](docs/ground-routes.md) and [vehicle profile configuration](docs/vehicle-scripts.md).

GitHub Actions uploads the successful Fabric build as a downloadable artifact. Open the completed workflow run and download the production JAR ZIP from its **Artifacts** section; artifacts are retained for 30 days.
