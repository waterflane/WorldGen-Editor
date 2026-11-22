# JSON presets

Save this preset as `example.json` in `config/worldgen_editor/presets` and select **WGE: Example Island** when creating a world.

```json
{
  "name": "Example Island",
  "enabled": true,
  "generation_version": 5,
  "outer_ocean": "minecraft:deep_ocean",
  "entries": [
    { "type": "island", "x": 0, "z": 0, "radius": 800 }
  ]
}
```

| Setting | Purpose |
| --- | --- |
| `name`, `enabled` | Set the world type label and enable WGE for this preset. |
| `entries` | Define procedural islands, archipelagos, ocean cutouts, and islands with contours exported by the editor. |
| `x`, `z`, `radius` | Place and size a basic island in blocks. |
| `painted_map` | Store land and ocean painted in the editor. Export it with the editor. |
| `coast` | Set target beach and shallow-ocean widths for an island. Requires generation version 4 or later. |
| `temperature` | Select land climates globally or per island. Global climate and extended categories require generation version 5. |
| `ocean_temperature`, `outer_ocean` | Set coastal ocean temperature and the biome beyond island influence, respectively. |

Generation version 3 adds painted maps and saved contours, version 4 adds custom coasts, and version 5 adds extended climates. Minecraft reads the generation configuration from an editor project. Set the seed separately when creating the world.

Coastal water uses ordinary ocean biomes unless a temperature is set in `ocean_temperature` or on the procedural entry. An explicit `outer_ocean` sets the biome farther offshore.

## Saved worlds and commands

WGE pins the effective configuration and generation version in `<world>/worldgen_editor/worldgen_editor.json`. Use `/worldgen_editor status` to inspect the active settings. Use `/worldgen_editor reload` to reread the selected JSON or `/worldgen_editor preset <file>` to select a different preset by filename without the final `.json`. Restart the world to apply updates. Existing chunks retain their original generation, so a changed preset can leave a boundary where new chunks meet old ones.
