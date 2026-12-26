# MTR4-ATC

A server-authoritative ATC / transponder addon for the Minecraft Transit Railway 4 fork.

## Repository policy

- The only development branch is main.
- Do not create feature branches.
- Target MTR source: https://github.com/nestaida4096/Minecraft-Transit-Railway-4, currently MTR 4.0.5 / Minecraft 1.20.4.
- The addon is developed separately and must not require users to modify the MTR jar.

## Goal

A wayside transponder block transmits an integer signal to a passing MTR vehicle. The server resolves the vehicle's resource-pack vehicle ID to a server-installed script, then invokes that script with a server-side context. The script—not the transponder block—owns the interpretation of the integer and all ATC / block-control logic.

The intended operating model resembles the block-occupancy and signal-control architecture of RealTrainMod, while respecting MTR4's vehicle/consist model.

## Initial architecture

1. **Wayside transponder**: a block entity stores its channel/identifier and signed 32-bit integer payload. It does not execute ATC logic.
2. **Server-side detection**: the server detects a vehicle crossing / entering the configured detection area. Client packets must not be authoritative for signal delivery.
3. **Vehicle identity**: resolve the MTR4 resource vehicle ID (the ID declared in the resource pack), separately from the runtime vehicle-instance ID.
4. **Script registry**: resolve the resource vehicle ID to a script installed on the server. Scripts are never downloaded from a client resource pack.
5. **Script runtime**: invoke a bounded server-side scripting API with a vehicle instance context, signal value, transponder position/ID, world and tick information.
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
- Keep train control policy in scripts; keep shared occupancy and safety invariants in the Java runtime.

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

The MTR fork's Gradle metadata identifies MTR 4.0.5 / Minecraft 1.20.4 and depends on Transport Simulation Core 0.0.1. The source-level inspection of TSC establishes a promising integration path:

- TSC owns one Simulator per dimension and advances it on its own simulation thread when threaded simulation is enabled.
- Simulator inherits the public sidings collection from Data.
- Siding.iterateVehicles(Consumer<Vehicle>) exposes the currently active consist objects.
- Each TSC Vehicle has a runtime instance ID, getHeadPositionAndTiltAngle(), and vehicleExtraData.immutableVehicleCars; each VehicleCar exposes its resource-pack ID via getVehicleId().
- Simulator.run(Runnable) is the supported way to marshal work onto the simulation thread. Conversely, Minecraft world/block access must remain on the logical server thread.

**Proposed detection pipeline:** hook the TSC simulation tick (only to copy immutable vehicle snapshots), publish those snapshots to a concurrent hand-off, then perform transponder lookup and script invocation on the Minecraft server thread. This avoids reading mutable TSC state from the Minecraft thread and avoids reading Minecraft world state from the TSC thread. The precise Mixin target and tick phase still require validation against the exact bundled 0.0.1 jar.

MTR's Init.main and TSC Main.simulators are private. Avoid depending on those fields if a tick hook directly on TSC Simulator is viable. This remains a prototype integration point, not a stable public addon API.

### Vehicle-to-script selection

MTR4's TSC Vehicle represents a complete running consist, while its immutableVehicleCars contains the individual resource vehicle IDs. The runtime ID identifies the active consist instance. Phase 0 must settle a deterministic policy for mixed consists. Initial recommendation: select the script from the leading car in the consist's current travel direction, but expose all car IDs and indexes to the script context. This prevents every trailer from independently starting a duplicate ATC controller.

## Development status

The repository was empty at initialization. This README records the initial architecture and the research gates; implementation should begin only after Phase 0 confirms the correct server-side integration point.
