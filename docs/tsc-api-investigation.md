# TSC API investigation

Date: 2026-12-26

## Scope and source identity

The selected runtime artifact is MTR 4.0.5 Fabric / Minecraft 1.20.1 (Modrinth version `5cxaj3g8`). The public MTR 4.0.5 source snapshot inspected here is commit `739dba4488fd17aaee9a601276387e315876f39e`; its `gradle.properties` targets Minecraft 1.20.4, so it is a source reference and not proof that the 1.20.1 jar is binary-identical.

That MTR source declares `org.mtr:Transport-Simulation-Core:0.0.1` as a shaded dependency. The TSC repository commit `f297074033ee752950d4f2d31b8aa18ce5864c10` is a source snapshot whose `gradle.properties` still declares version `0.0.1`. It is therefore the closest public source match found for the dependency coordinate. The exact MTR 4.0.5 Fabric 1.20.1 artifact resolved by the project has now been inspected in Actions #407. Its embedded TSC classes are present and report class-file major 52 (Java 8), clearing the Java 17 bytecode compatibility concern for this resolved artifact. The workflow records the artifact SHA-256 and exact API signatures; this does not imply that every MTR 4.0.5 distribution uses identical bytes.

## Relevant API

### Simulator and threading

- `org.mtr.core.simulation.Simulator` extends `Data`.
- `Data.sidings` is a public collection of `Siding` objects.
- `Simulator.dimension` is public and identifies the dimension.
- `Simulator.tick()` is public.
- `Simulator.run(Runnable)` is public and queues work for the simulator thread.
- In the inspected source, the simulator tick calls `Siding.simulateTrain(...)` before draining the queued runnables. A runnable submitted with `run` therefore executes on the simulator thread after that tick's vehicle simulation and before the next simulation step.
- TSC `Main` keeps its simulator collection private. MTR Fabric `Init.main` is also a private static field. There is no simple public MTR addon getter for the per-dimension `Simulator` list in the inspected source.

### Siding and vehicle enumeration

- `Siding` owns a **private** `Set<Vehicle> vehicles`.
- `Siding.simulateTrain(...)` is public and iterates/simulates the active vehicles internally.
- There is no public `Siding.iterateVehicles(Consumer<Vehicle>)` method in the inspected 0.0.1 source snapshot. Do not write an adapter assuming that method exists; a similarly named iterator in newer source is not proof of 0.0.1 availability.
- `Siding.iterateVehiclesAndRidingEntities(...)` is public but exposes rider records, not the full vehicle collection. It is not an adequate replacement for vehicle enumeration.

### Vehicle identity and position

- `Vehicle` extends the generated vehicle schema, which in turn inherits the ID-bearing data model. `getId()` returns the runtime vehicle/consist instance ID.
- `Vehicle.vehicleExtraData` is public.
- `Vehicle.getIsOnRoute()`, `getReversed()`, `isMoving()`, `getHeadPosition()`, and `getVehicleCarsAndPositions()` are public in the resolved binary. `Vehicle.simulate(...)` receives the live vehicle-position maps used by TSC's occupancy checks.
- `VehicleExtraData.immutableVehicleCars` and `immutablePath` are public immutable lists.
- `VehicleCar.getVehicleId()` returns the resource-pack vehicle ID for an individual car.
- `getHeadPositionAndTiltAngle()` returns a position vector and tilt angle. `getVehicleCarsAndPositions()` returns per-car bogie positions, which can be copied into immutable primitive snapshots for spatial checks.
- The runtime consist ID and each car's resource-pack ID are distinct identities and must remain distinct in the addon model.
- The consist's `reversed` state must be considered when selecting the leading car. A fixed array index is not always the leading car in the current travel direction.

## Exact occupancy data structures (resolved MTR 4.0.5 binary)

Actions #407 confirmed these signatures in the actual resolved artifact:

- `VehiclePosition` stores private blocked-segment entries and exposes `addSegment(double, double, long)` and `getClosestOverlap(double, double, boolean, long)`.
- The live occupancy index passed to `Vehicle.simulate(...)` is nested: `Position -> Position -> VehiclePosition`, held in an `ObjectArrayList` for the simulation pass.
- `Position` exposes block coordinates through `getX()`, `getY()`, and `getZ()`.
- `PathData` exposes `getRail()`, `getStartDistance()`, `getEndDistance()`, `isSameRail(...)`, `isOppositeRail(...)`, ordered endpoints, `isSignalBlocked(...)`, and `getSignalColors()`.
Bytecode from Actions #409/#410 establishes the semantics, not merely the signatures:

- `Vehicle.writeVehiclePositions` calls `VehiclePosition.addSegment(start, end, this.id)`; the third argument is the runtime consist ID.
- `VehiclePosition.getClosestOverlap(start, end, reversePositions, excludedId)` skips segments whose ID equals `excludedId`. It returns the nearest gap from the direction-dependent query boundary, or `-1` when no segment overlaps the query interval. It is not an absolute route distance and does not return the other consist ID.
- TSC's private `getBlockedBounds(path, routeStart, routeEnd)` clamps route-global distances to the current `PathData` and converts them to the physical rail coordinate interval, accounting for `PathData.reversePositions`.
- TSC's `railBlockedDistance` iterates the vehicle's remaining `immutablePath`, queries both occupancy snapshots (indices 0 and 1), excludes the current vehicle ID, and adds the route-distance offset before returning. It also checks signal state and applies the transport mode's stopping-space margin.
- The add-on adapter mirrors the occupancy portion only: it queries the same two snapshots and native path bounds, excludes self, and returns the physical gap to the nearest occupied interval. It intentionally does not include signal-block distance or stopping-space margins. The blocker ID is not exposed by the public `VehiclePosition` API, so this implementation reports distance, not a separate leading-consist ID.

The adapter returns `NaN` if the path or either snapshot is unavailable; the dynamic profile then selects its configured unknown-safe value. A valid path with no occupied interval within the configured horizon returns positive infinity and selects the configured clear value.

## Recommended server-authoritative hook

The best source-level hook is a Mixin at the tail of `Vehicle.simulate(...)`:

1. The method is called for each vehicle during `Siding.simulateTrain(...)`.
2. The same base simulation method is also called by the client-side vehicle extension. The `Vehicle` class has a private final `isClientside` flag, so the Mixin must shadow/check it and immediately skip client-side instances.
3. After the method returns, copy only immutable data: dimension identity, runtime vehicle ID, on-route/reversed/moving flags, head vector, and ordered car resource IDs (plus optional per-car bogie vectors).
4. Publish that snapshot to a concurrent hand-off. Do not access Minecraft `World`, block entities, or mutable world state from the TSC simulation thread.
5. Drain snapshots/events on the logical Minecraft server thread, where transponder block entities and world state can safely be read.
6. If the TSC simulation is threaded, the Mixin runs on the TSC executor. If threaded simulation is disabled, MTR calls `Main.manualTick()` from its server-tick callback and the hook runs on that caller thread. The implementation must support both modes without assuming a fixed thread.

This is preferable to iterating `Siding.vehicles` reflectively: the vehicle simulation method is a per-instance lifecycle point and does not require reading the private set.

## Vehicle control dispatch

`VehicleExtraData.setPowerLevel(int)`, `setSpeedTarget(double)`, and `setStoppingPoint(double)` are protected in the inspected source. Vehicle control therefore needs a narrowly scoped Mixin invoker/accessor rather than reflection or direct access from the common module.

All changes to TSC vehicle state must be marshalled through the owning `Simulator.run(...)` queue. Do not mutate a `Vehicle` or its `VehicleExtraData` from the Minecraft server thread when TSC threaded simulation is enabled.

The remaining design detail is how to obtain the owning `Simulator` safely. TSC `Main.simulators` and MTR `Init.main` are private. Candidates are an accessor to the vehicle's inherited `data` reference (after confirming the exact superclass field in the resolved jar), or a small registry populated/cleared by Mixin hooks on `Simulator` construction and shutdown. Prefer the former if the exact jar permits a stable accessor.

## Compatibility check: Java bytecode

The TSC source snapshot `f2970740` still declares version `0.0.1`, but its Gradle build uses a Java 21 toolchain. The inspected MTR build helper selects Java 17 for Minecraft 1.20.1. This is a compatibility warning: if the actual resolved TSC 0.0.1 jar was built from that source configuration, Java 17 cannot load its Java 21 bytecode.

The resolved Modrinth 1.20.1 jar was inspected in Actions #407. The checks include:
- SHA-256 and manifest/dependency metadata;
- TSC class-file major version (Java 17 = 61; Java 21 = 65);
- presence of the API signatures listed above.

Do not infer compatibility for a different MTR artifact from this result. Re-run the binary inspection whenever the MTR dependency coordinate changes.

## Implementation status (Actions #410)

The server-side `Vehicle.simulate(...)` hook now passes the exact TSC occupancy snapshots to `TscOccupancyDistance`. The adapter uses TSC's `getBlockedBounds` through a narrow Mixin invoker and `VehiclePosition.getClosestOverlap` directly. It only runs while at least one loaded dynamic terminal exists in the dimension, and its search horizon is the largest configured profile threshold.

Dynamic terminal crossings now select their signed 32-bit output from the measured occupied-interval distance. Missing path/snapshot data remains unknown-safe; a valid search with no occupied interval is explicitly clear. Common tests cover distance-band selection and unavailable-observation fallback. Actions #410 passed common tests, the Fabric 1.20.1 build, exact binary inspection, and production JAR upload.

Limitations still open:
- The public TSC interval query does not expose the blocking consist ID; current output is nearest occupied-interval distance, not a separately reported consist identity.
- Opposing occupancy on the same physical path is conservatively treated as an obstruction.
- No live Minecraft world test has been performed. Validate the Mixin application and observed distances in a backed-up test world before treating dynamic mode as production-verified.
- This adapter is specific to the exact resolved MTR/TSC API. Re-run binary inspection when the dependency changes.

No public `Siding.iterateVehicles` assumption, custom occupancy tracker, Euclidean distance, or direct cross-thread vehicle mutation is acceptable.
