# Vehicle signal profiles

Server-owned declarative profiles are used; client resource packs never provide executable code.

`config/mtr4-atc/vehicles.json` maps exact leading-car resource IDs to files under `config/mtr4-atc/scripts/`.

Manifest:
```json
{"apiVersion":1,"vehicles":{"example:metro_cab":"metro.json"}}
```

Profile:
```json
{"apiVersion":1,"signals":{"-1":{"powerLevel":0,"speedTarget":0.0},"10":{"powerLevel":4,"speedTarget":60.0},"20":{"powerLevel":2,"speedTarget":25.0}}}
```

`speedTarget` is a maximum speed in **km/h**. For example, `25.0` means 25 km/h. The runtime converts this to MTR's metres-per-millisecond unit. A known signal action with no `speedTarget` removes the ATC speed cap; a signal key that is not present leaves the previous state unchanged. Setting `speedTarget: 0.0` applies a zero-speed cap.

The leading car is selected from consist order, reversing the index when TSC reports the consist reversed. Each exact signed 32-bit signal maps to an optional MTR power level and/or ATC speed cap. Power is clamped to MTR's advertised maximum. ATC limits are stored per live server-side Vehicle and applied after each MTR simulation step. They only clamp speed when MTR's own calculated speed is higher, preserving stricter route and block restrictions. When the vehicle leaves service, is unregistered, or its target expires, the stored cap is discarded.

API v1 limits the manifest to 256 vehicles, each profile to 256 entries and each JSON file to 64 KiB. Invalid input disables all profiles. Actions execute on the owning TSC simulator thread; arbitrary JavaScript or client-supplied code is not executed. Profiles load automatically when the server starts and can be reloaded with `/mtr4atc reload`.
