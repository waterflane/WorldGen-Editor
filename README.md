# WorldGen Editor

Create island worlds in Minecraft from JSON presets or maps drawn in the companion editor.

[Features](#features) · [Quick Start](#quick-start) · [Compatibility](docs/compatibility.md) · [Contributing](docs/architecture.md) · [License](#license) · [Wiki](https://github.com/waterflane/WorldGen-Editor/wiki)

## Features

- Generate individual islands, archipelagos, and ocean cutouts.
- Draw land and ocean in the [WorldGen Editor Preview](https://github.com/waterflane/WorldGen-Editor-Preview), or edit a [JSON preset](JSON_GUIDE.md).
- Adjust coast widths and biome temperatures. Preview base terrain and biomes before creating a world.
- Give presets names and select them from Minecraft's world creation screen.

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.230–21.1.x |
| Java | 21 or newer |
| WorldGen Editor | 0.4.0-b1 |

See [compatibility](docs/compatibility.md) for tested world generation mods and preview limits.

## Quick Start

1. Install the WGE JAR for Minecraft 1.21.1 and NeoForge in your instance's `mods` directory, then launch Minecraft.
2. Use a built-in map, or put an exported preset or `.wge.json` editor project in the instance's `config/worldgen_editor/presets` directory.
3. In **Create New World → World**, cycle **World Type** to **WGE: &lt;map name&gt;**. Set the same numeric seed as in the preview if you want to reproduce the map.

> [!NOTE]
> Each WGE world stores its own copy of the preset. Editing the original file does not update a saved world. See [saved worlds and commands](JSON_GUIDE.md#saved-worlds-and-commands).

## License

[CC BY-NC-SA 4.0](LICENSE.txt).
