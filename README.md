<div align="center">

<img src="docs/images/banner.png" alt="WorldGen Editor" width="100%">

# WorldGen Editor

**Design custom island worlds, lagoons, and archipelagos in a visual map editor — then generate them natively in Minecraft with vanilla caves, structures, and modded biomes intact.**

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20%7C%201.20.1-2ea44f?style=flat-square)](docs/compatibility.md)
[![Loaders](https://img.shields.io/badge/Loaders-NeoForge%20%7C%20Forge-orange?style=flat-square)](docs/compatibility.md)
[![Version](https://img.shields.io/badge/Version-0.4.0-blue?style=flat-square)](#requirements)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue?style=flat-square)](LICENSE.txt)

[Features](#features) · [Screenshots](#screenshots) · [Quick Start](#quick-start) · [Compatibility](docs/compatibility.md) · [Map Format](docs/map-format.md) · [Architecture](docs/architecture.md) · [Companion Preview](https://github.com/waterflane/WorldGen-Editor-Preview) · [Wiki](https://github.com/waterflane/WorldGen-Editor/wiki)

</div>

---

<p align="center">
  <img src="docs/images/preview-hero-biomes.png" alt="Lagoon map in WorldGen Editor Preview with relief shading and Y height readout" width="49%">
  <img src="docs/images/ingame-lagoon-bay.png" alt="Generated Lagoon channel and bay in Minecraft 1.21.1" width="49%">
</p>

## Features

- **Visual Map & Coastline Editor** — Draw islands and oceans on separate **`Painted land`** and **`Painted ocean`** brush layers in the [WorldGen Editor Preview](https://github.com/waterflane/WorldGen-Editor-Preview), then assemble strokes into movable, scalable, rotatable **`outlined_island`** and **`outlined_ocean`** objects.
- **Exact Coasts & Ocean Carving** — Configure block-accurate **`Beach width`** and **`Shallow ocean width`** per island (`Custom coast`), and use carving or non-carving ocean objects (`Carve land`) to cut bays and straits through any island or recolor open water.
- **Climates & Ocean Temperatures** — Set map-wide or per-island land climates (including vanilla presets and modded categories), global **`Coastal ocean temperature`**, per-ocean temperatures (`Natural`, `Temperate`, `Cold`, `Warm`), and biome exclusions.
- **Real Java Biome & Height (`Y`) Preview** — Inspect exact Minecraft surface biomes, `Base relief shading`, fixed height slices (`Y = 300 / 64 / 0 / -32`), and live terrain height (`Y`) readouts in the HUD and hover tooltip before launching the game.
- **Modpack Preview Support (1.21.1 NeoForge)** — Import any NeoForge 1.21.1 instance or `mods` folder directly inside the previewer to inspect real modded biomes alongside `Biomes O' Plenty`, `Terralith`, `Tectonic`, `TerraBlender`, and `Lithostitched`.
- **Live World Preset Discovery** — Drop exported `.json` presets or `.wge.json` editor projects into `config/worldgen_editor/presets/` and select **`WGE: <Map Name>`** directly on Minecraft's **Create New World → World** screen.
- **Vanilla Pipeline Preserved** — Keeps vanilla terrain noise, caves, ores, aquifers, structures, and modded surface rules intact inside every generated island.

## Screenshots

| Painting Land & Ocean Layers | Assembled Contour Objects & Coasts |
| :---: | :---: |
| <img src="docs/images/preview-painting-layers.png" alt="Separate Painted land and Painted ocean layers"> | <img src="docs/images/preview-assembled-objects.png" alt="Assembled outlined_island and outlined_ocean with Warm ocean climate"> |

| Multi-Island Climates & Height (`Y`) Readout | Modded Biomes Preview (Biomes O' Plenty) |
| :---: | :---: |
| <img src="docs/images/preview-climate-slices.png" alt="Multi-island preset with climates, Central Strait, Western Archipelago, and Y height readout"> | <img src="docs/images/preview-modded-biomes.png" alt="Modded Biomes O' Plenty Fungal Jungle island preview with custom coast and Y 65 tooltip"> |

| Lagoon Aerial View in Minecraft 1.21.1 | Small Island Aerial View in Minecraft 1.21.1 |
| :---: | :---: |
| <img src="docs/images/ingame-lagoon-overview.png" alt="Full Lagoon island aerial view generated in Minecraft 1.21.1"> | <img src="docs/images/ingame-island-coast.png" alt="Full Small Island aerial view generated in Minecraft 1.21.1"> |

## Requirements

| Component | 1.21.1 (This Branch: `1.21.1/dev`) | 1.20.1 ([`1.20.1/dev` Branch](https://github.com/waterflane/WorldGen-Editor/tree/1.20.1/dev)) |
| --- | --- | --- |
| **Minecraft** | `1.21.1` | `1.20.1` |
| **Mod Loader** | NeoForge `21.1.230–21.1.x` | Forge `47.4.20` |
| **Java** | `21+` | `17+` |
| **Mod Version** | `0.4.0` | `0.4.0` |

See [Compatibility](docs/compatibility.md) for the full list of tested worldgen mods (`Biomes O' Plenty`, `Terralith`, `Tectonic`, `TerraBlender`, `Lithostitched`).

## Quick Start

1. Install the **WorldGen Editor `0.4.0`** JAR in your instance's `mods/` directory and launch Minecraft.
2. Create a new world, open **Create New World → World**, and cycle **World Type** to a built-in preset:
   - **`WGE: Lagoon`** — cold coastal lagoon island with custom shoreline (`generation_version: 5`)
   - **`WGE: Islands`** — mixed spawn island, central strait, eastern highlands, and western archipelago
   - **`WGE: Small Island`** — compact starter island surrounded by deep ocean
   - **`WGE: Empty Ocean`** — blank ocean canvas
3. Or design your own map in the [WorldGen Editor Preview](https://github.com/waterflane/WorldGen-Editor-Preview), save/export it as `.wge.json` or `.json` into `config/worldgen_editor/presets/`, and select **`WGE: <Map Name>`** in Minecraft (using the same numeric seed if you want to match the preview).

<p align="center">
  <img src="docs/images/ingame-world-types.png" alt="WGE: Lagoon selected on the Create New World screen" width="78%">
</p>

> [!NOTE]
> Each WGE world pins its own preset snapshot in `<world>/worldgen_editor/worldgen_editor.json`. Editing files in `config/worldgen_editor/presets/` does not alter existing worlds unless you run `/worldgen_editor reload` and restart the world (new chunks only).

## Commands

| Command | Description |
| --- | --- |
| `/worldgen_editor status` | Show effective state, active preset, generation version, and entry count. |
| `/worldgen_editor reload` | Re-read and pin updated preset JSON for future chunks (restart world to apply). |
| `/worldgen_editor preset <name>` | Switch the world's preset by filename (without `.json`). |
| `/worldgen_editor enable` / `disable` | Toggle WGE generation for the current world. |
| `/worldgen_editor migrate` | Migrate the pinned world snapshot generation version. |

## Documentation

- [Map & Preset Format Reference (`generation_version: 5`)](docs/map-format.md)
- [Mod Compatibility & Preview Limits](docs/compatibility.md)
- [Architecture & Build Guide](docs/architecture.md)
- [WorldGen Editor Preview Repository](https://github.com/waterflane/WorldGen-Editor-Preview)
- [GitHub Wiki](https://github.com/waterflane/WorldGen-Editor/wiki)

## License

Copyright © 2026 **waterflane**. Licensed under the [Apache License 2.0](LICENSE.txt).
