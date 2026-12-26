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

The leading car is selected from consist order, reversing the index when TSC reports the consist reversed. Each exact signed 32-bit signal maps to an optional MTR power level and/or speed target. Power is clamped to MTR's advertised maximum. Unknown signals do nothing. API v1 limits the manifest to 256 vehicles, each profile to 256 entries and each JSON file to 64 KiB. Invalid input disables all profiles. Actions execute on the owning TSC simulator thread through invokers for the protected setters; arbitrary JavaScript or client-supplied code is not executed.
