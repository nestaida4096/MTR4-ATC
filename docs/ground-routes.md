# Ground routes and wayside outputs

## GUI-first configuration

All normal track-section, transponder and route configuration is performed through the in-game ATC management screen. Press `O` while in a world.

- Place `mtr4_atc:track_section` blocks to define logical track sections. Each marker receives a persistent opaque section ID automatically.
- Place `mtr4_atc:transponder` blocks. Each receives a persistent opaque transponder ID and fallback signal value `0`.
- The management screen lists only markers loaded in the player's current dimension.
- Select one or more section markers, choose the protected section, optionally choose a look-ahead section, and select conflicting routes.
- The server generates the route ID. The GUI never asks for route IDs, coordinates, internal marker IDs, CSV lists or raw signal integers.
- Default outputs are STOP=`0`, CAUTION=`1`, PROCEED=`2`.
- Existing routes can be selected, previewed, edited, duplicated, enabled/disabled and deleted from the same screen. Duplicating creates a draft with a new server-generated route ID; select a different transponder before saving. A route holding an active reservation cannot be edited, disabled or deleted.

The client sends only selections to the server. The server checks operator permission, verifies that every selected block entity still exists in a loaded chunk and the active dimension, validates route membership and conflict references, persists the configuration atomically, and updates the live ground-side route runtime. Client-side state is never authoritative.

A section marker initially represents one logical section. Select multiple markers and use **Group sections** to give them one server-generated shared section ID. Grouped markers must be in the same chunk so they become unavailable together when that chunk unloads. Grouping is rejected while any saved route references the old section IDs; edit or delete those routes first. Unloaded marker chunks are not force-loaded and are treated as unavailable.

## Persistence and migration

Route definitions remain stored in `config/mtr4-atc/routes.json` for server persistence and migration. This file is an internal data store, not a normal editing interface. Do not edit it while the server is running. Existing route definitions created by earlier versions are loaded on startup and appear in the GUI when their markers are loaded.

Manual `/mtr4atc route`, `/mtr4atc section`, `/mtr4atc transponder`, and `/mtr4atc signal` configuration commands are no longer registered. `/mtr4atc reload` remains available for reloading vehicle signal profiles.

## Build artifacts

Use the production JAR from the latest successful GitHub Actions artifact. Install it on both the server and clients. CI runs common tests, the Fabric build and binary inspection; it does not start Minecraft client or server.
