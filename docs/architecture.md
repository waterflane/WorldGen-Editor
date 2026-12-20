# Architecture & Contributing (Minecraft 1.20.1 · Forge)

## How Generation Works

WorldGen Editor validates a named preset (`.json` or `.wge.json`) when a WGE world is selected and pins the effective configuration and `generation_version` (`1–5`) in `<world>/worldgen_editor/worldgen_editor.json`. On server startup, the pinned snapshot and world seed are bound into a thread-safe `GenerationContext` before noise and biome sampling begin.

| Module | Responsibility |
| --- | --- |
| [`common/`](../common/) | Preset/project parsing (`IslandConfigLoader`, `PresetDocument`), sparse RLE masks (`PaintedMap`), island/ocean mask composition (`IslandMask`), distance-based coasts (`CoastField`), biome rules (`IslandBiomeRules`, `IslandBiomeSource`), density functions, and `/worldgen_editor` commands. |
| [`forge/`](../forge/) | Forge 47.4.20 registry hooks, live preset discovery scanning `config/worldgen_editor/presets/`, world lifecycle events, and TerraBlender compatibility glue. |
| [`preview-engine/`](../preview-engine/) | Java 17 preview runtime (`PreviewServer`, `PreviewWorld`) used as the `forge-1.20.1` target by the protocol-4 preview launcher. |

See [Map & Preset Format Reference](map-format.md) for the `generation_version: 5` specification (`outlined_island`, `outlined_ocean`, `painted_map`, `painted_ocean`, `coast`, and climate fields).

## Build & Test

Target **Java 17** (with Gradle daemon running on Java 21 for Loom toolchain) and **Forge 47.4.20**:

```powershell
.\gradlew.bat check --no-daemon
.\gradlew.bat releaseJars --no-daemon
```

- `check` runs `:common` and `:preview-engine` test suites.
- `releaseJars` writes the loader-ready mod JAR to `release/worldgen-editor-forge-1.20.1-0.4.0-b1.jar`.

## Companion Preview Setup

To include the `forge-1.20.1` runtime in the [WorldGen Editor Preview](https://github.com/waterflane/WorldGen-Editor-Preview), prepare this checkout with:

```powershell
.\gradlew.bat :preview-engine:preparePreview --no-daemon
```

Then start `.\start-preview.ps1` from the preview repository (which auto-discovers both `1.21.1` and `1.20.1` Git worktrees).
