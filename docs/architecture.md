# Architecture & Contributing (Minecraft 1.21.1 · NeoForge)

## How Generation Works

WorldGen Editor validates a named preset (`.json` or `.wge.json`) when a WGE world is selected and pins the effective configuration and `generation_version` (`1–5`) in `<world>/worldgen_editor/worldgen_editor.json`. On server startup, the pinned snapshot and world seed are bound into a thread-safe `GenerationContext` before noise and biome sampling begin.

| Module | Responsibility |
| --- | --- |
| [`common/`](../common/) | Preset/project parsing (`IslandConfigLoader`, `PresetDocument`), sparse RLE masks (`PaintedMap`), island/ocean mask composition (`IslandMask`), distance-based coasts (`CoastField`), biome rules (`IslandBiomeRules`, `IslandBiomeSource`), density functions, and `/worldgen_editor` commands. |
| [`neoforge/`](../neoforge/) | NeoForge registry hooks, live preset discovery (`ClientPresets` scanning `config/worldgen_editor/presets/`), world lifecycle events, and TerraBlender compatibility glue. |
| [`preview-engine/`](../preview-engine/) | Headless Java preview server (`PreviewServer`, `PreviewWorld`, `ProfileManager`) that evaluates the exact Minecraft + WGE biome and surface height pipeline, plus isolated modpack/mods snapshot preparation (`NestedPreviewLibraries`). |
| [`preview-launcher/`](../preview-launcher/) | Loopback HTTP gateway (`PreviewRouter`, protocol 4) routing requests between the browser UI and isolated `neoforge-1.21.1` / `forge-1.20.1` runtimes. |

## Bundled Presets

Built-in presets shipped in `common/src/main/resources/assets/worldgen_editor/presets/`:

- `default.json` — **WGE: Islands** (mixed spawn island, central strait, eastern highlands, western archipelago)
- `lagoon.json` — **WGE: Lagoon** (gen v5 cold coastal lagoon island with custom coast)
- `small_island.json` — **WGE: Small Island** (compact starter island)
- `custom_map.json` — **WGE: Empty Ocean** (gen v3 blank ocean template)

See [Map & Preset Format Reference](map-format.md) for the full `generation_version: 5` specification (`outlined_island`, `outlined_ocean`, `painted_map`, `painted_ocean`, `coast`, and climate fields).

## Build & Test

Target **Java 21+** and **NeoForge 21.1.230+**. From the repository root:

```powershell
.\gradlew.bat check --no-daemon
.\gradlew.bat releaseJars --no-daemon
```

- `check` runs `:common` parity/config/coast/painted/preset/state tests and `:preview-engine` context/import/climate tests.
- `releaseJars` writes the loader-ready mod JAR to `release/worldgen-editor-neoforge-0.4.0-b1.jar`.

## Companion Preview Setup

Keep the [WorldGen Editor Preview](https://github.com/waterflane/WorldGen-Editor-Preview) repository beside this repository, prepare the preview runtime, and launch it:

```powershell
.\gradlew.bat :preview-launcher:prepareLauncher :preview-engine:preparePreview --no-daemon
```

Then run `.\start-preview.ps1` from the preview repository (pass `-Prepare` only when Java sources have changed).
