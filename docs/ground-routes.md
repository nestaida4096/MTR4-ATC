# Ground routes and wayside outputs

Routes are explicitly configured by an operator on the logical server. Track adjacency is never inferred from marker proximity.

## Blocks and commands

- `mtr4_atc:track_section`: loaded marker volume; multiple markers may share a section ID.
- `mtr4_atc:transponder`: crossing trigger with signed 32-bit fallback output.

All commands require permission level 2:

- `/mtr4atc section <x> <y> <z> <sectionId>`
- `/mtr4atc transponder <x> <y> <z> <transponderId> <fallbackInt32>`
- `/mtr4atc signal <x> <y> <z> <fallbackInt32>` (legacy form; preserves the current transponder ID)
- `/mtr4atc route <routeId> <transponderId> <protectedSection> <nextSection|-> <sectionsCsv> <conflictsCsv|-> <stopInt> <cautionInt> <proceedInt>`
- `/mtr4atc reload` (reloads bounded JSON vehicle profiles)

Example:

```text
/mtr4atc section 0 64 0 A
/mtr4atc section 16 64 0 B
/mtr4atc section 32 64 0 C
/mtr4atc transponder 0 65 0 tp-east 0
/mtr4atc route east tp-east A C A,B - -1 2 3
```

The protected section must be part of the reserved route; the look-ahead section must be outside it. CSV lists contain no spaces; use `-` for an empty conflict list or no look-ahead section. IDs are case-sensitive. Route definitions are written to `config/mtr4-atc/routes.json`; they load automatically on server startup. Routes may be registered while chunks are unloaded, but their sections remain unavailable and reservation fails safely until section markers for those IDs are loaded. To replace a route or transponder binding, edit `routes.json` and restart the server.

When the configured transponder is crossed, the server attempts to reserve the route for that runtime consist. A conflicting, occupied, unloaded or out-of-service route yields the configured STOP integer. An occupied/reserved look-ahead section yields CAUTION; otherwise a successfully reserved route yields PROCEED. Missing aspect mappings yield integer zero. The reservation is released after the consist has occupied the route and its complete tracked footprint has left all route sections. Reservations and occupancy are exclusively ground-owned.

Route definitions persist in `config/mtr4-atc/routes.json`. The store is bounded to 256 KiB and 256 routes and validates IDs and section references before loading. The transponder's fallback integer is used when no route is bound to its ID.

## Build artifacts

Every successful GitHub Actions build uploads the production Fabric JAR as an artifact named `MTR4-ATC-fabric-mc1.20.1-<commit-sha>`. Open the completed workflow run, scroll to **Artifacts**, and download the ZIP. Source and development JARs are excluded. Artifacts expire after 30 days.
