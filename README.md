# WorldGen Editor (Minecraft 1.20.1 · Forge)

Create custom island worlds, lagoons, and archipelagos in Minecraft 1.20.1 from maps drawn in the [WorldGen Editor Preview](https://github.com/waterflane/WorldGen-Editor-Preview) or JSON presets.

> [!NOTE]
> This is the **Minecraft 1.20.1 Forge** branch (`1.20.1/dev`). For the full showcase, screenshots, and modpack-preview launcher, see the primary [`1.21.1/dev`](https://github.com/waterflane/WorldGen-Editor/tree/1.21.1/dev) branch.

[Features](#features) · [Requirements](#requirements) · [Quick Start](#quick-start) · [Commands](#commands) · [Compatibility](docs/compatibility.md) · [Map Format](docs/map-format.md) · [Architecture](docs/architecture.md) · [License](#license)

## Features

- Generate procedural islands, archipelagos, and ocean cutouts, or draw custom islands and oceans in the companion editor (`outlined_island`, `outlined_ocean`, `painted_map`, `painted_ocean`).
- Configure per-island beach & shallow-ocean widths (`coast`), map/island climates, and coastal ocean temperatures (`generation_version: 5`).
- Preserves vanilla caves, ores, structures, and tested worldgen mods (`Biomes O' Plenty`, `Terralith`, `Tectonic`, `TerraBlender`, `Lithostitched`).
- Built-in world presets: **`WGE: Lagoon`**, **`WGE: Islands`**, **`WGE: Small Island`**, and **`WGE: Empty Ocean`**, plus live discovery of `.json` / `.wge.json` files in `config/worldgen_editor/presets/`.

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | `1.20.1` |
| Forge | `47.4.20` (tested) |
| Java | `17` or newer |
| WorldGen Editor | `0.4.0` |

See [Compatibility](docs/compatibility.md) for tested mod versions.

## Quick Start

1. Place the WorldGen Editor `0.4.0` Forge JAR in your instance's `mods/` directory and launch Minecraft.
2. Put an exported `.json` preset or `.wge.json` editor project in `config/worldgen_editor/presets/`, or choose a built-in preset.
3. In **Create New World → World**, cycle **World Type** to **`WGE: <map name>`**. Enter the same numeric seed as in the previewer to reproduce the layout.

## Commands

- `/worldgen_editor status` — inspect active preset, generation version, and world state.
- `/worldgen_editor reload` — re-read and pin updated preset JSON (restart world to apply to new chunks).
- `/worldgen_editor preset <name>` — switch preset by filename (without `.json`).
- `/worldgen_editor enable` / `disable` — toggle WGE generation for the current world.
- `/worldgen_editor migrate` — migrate the pinned world snapshot generation version.

## License

Copyright © 2026 **waterflane**. Licensed under the [Apache License 2.0](LICENSE.txt).
