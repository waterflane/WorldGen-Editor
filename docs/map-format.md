# Map & Preset Format Reference (`generation_version: 5`)

WorldGen Editor stores island layouts in `config/worldgen_editor/presets/` using either:

- **Editor project files (`.wge.json`)** — contain both the generation `config` and editor metadata (`seed`, camera `view`, `target`, `profile`).
- **Standalone presets (`.json`)** — contain only the generation configuration.

Minecraft discovers **both** formats automatically on the **Create New World → World** screen as `WGE: <name>`.

---

## 1. Document Envelopes

### Editor Project (`.wge.json`)

```json
{
  "format": "wge-map-project",
  "version": 1,
  "name": "Lagoon",
  "seed": "6",
  "config": {
    "enabled": true,
    "generation_version": 5,
    "name": "Lagoon",
    "outer_ocean": "minecraft:deep_ocean",
    "ocean_temperature": "cold",
    "entries": [],
    "painted_map": { "version": 1, "step": 4, "size": 64, "tiles": [] },
    "painted_ocean": { "version": 1, "step": 4, "size": 64, "tiles": [] }
  },
  "editor": {
    "radius": 64,
    "roughness": 0.25,
    "target": "neoforge-1.21.1",
    "profile": { "id": "vanilla", "worldPreset": "minecraft:normal" },
    "view": { "x": 0, "z": 0, "blocksPerPixel": 4 }
  }
}
```

When Minecraft loads a `.wge.json` project as a world preset, it reads `config` and ignores `editor` and `seed` (world seed is always controlled by Minecraft's world creation screen).

### Top-Level `config` Fields

| Field | Type | Description |
| --- | --- | --- |
| `name` | string (`1–120` chars) | Display label shown in Minecraft (`WGE: <name>`). |
| `enabled` | boolean | Enables or disables WGE generation for this preset (default `true`). |
| `generation_version` | integer (`1–5`) | Engine rule set. Inferred automatically from used features when omitted. |
| `outer_ocean` | resource ID | Biome placed outside island influence (default `minecraft:deep_ocean`). |
| `temperature` | string | Global land climate (`standard`, `natural`, `cold`, `temperate`, `warm`, `minecraft:mushroom`, or mod category). Requires v5 for global/extended categories. |
| `ocean_temperature` | string | Global coastal ocean override (`temperate`, `cold`, `warm`). Omit for island-driven or default ocean biomes. |
| `entries` | array | Ordered list of island, ocean, and archipelago objects. |
| `painted_map` | sparse tile grid | Freehand painted land layer. Requires v3+. |
| `painted_ocean` | sparse tile grid | Freehand painted ocean layer (carves land). Requires v5. |

---

## 2. How Modern Islands & Oceans Are Stored (v5 Editor Format)

The companion editor separates freehand brush strokes (`painted_map`, `painted_ocean`) from movable, scalable vector-contour objects (`outlined_island`, `outlined_ocean`).

### Assembled Contour Objects (`outlined_island` & `outlined_ocean`)

When a connected painted region is converted into an object, its feathered mask is extracted into an `outline` block anchored at `(x, z)`:

```json
{
  "type": "outlined_island",
  "name": "Lagoon Island",
  "x": 328,
  "z": -44,
  "radius_x": 280,
  "radius_z": 244,
  "rotation": 0,
  "temperature": "cold",
  "biome_patch_size": 512,
  "roughness": 0,
  "shore_width": 0.001,
  "coast": {
    "beach_width_blocks": 16,
    "shallow_ocean_width_blocks": 128
  },
  "outline": {
    "radius_x": 280,
    "radius_z": 244,
    "mask": {
      "version": 1,
      "step": 4,
      "size": 64,
      "tiles": []
    }
  }
}
```

- **`outlined_island`**:
  - Supports scaling (`radius_x`, `radius_z`), rotation (`rotation` in degrees), climate (`temperature`, `exclude_biomes`, `biome_patch_size`), and `coast`.
  - `outline.radius_x` and `outline.radius_z` record the reference extents at conversion time so resizing `radius_x` / `radius_z` scales the contour smoothly.
- **`outlined_ocean`**:
  - Created by converting a component from `painted_ocean`.
  - Supports `temperature` restricted to ocean climates: `standard` (default outer ocean), `natural`, `temperate`, `cold`, `warm`.
  - Supports `carve_land` (boolean, default `true`): when `true`, carves through all islands underneath (including `outlined_island` and `painted_map`); when `false`, recolors water without cutting land.

### Sparse RLE Tile Format (`painted_map`, `painted_ocean`, `outline.mask`)

Painted layers and object contours share a compact sparse tile grid:

| Field | Value | Meaning |
| --- | --- | --- |
| `version` | `1` | Tile encoding version. |
| `step` | `4` | World blocks per grid sample (`4×4` blocks per cell). |
| `size` | `64` | Samples per tile axis (`64×64 = 4096` cells, covering `256×256` blocks). |
| `tiles` | array | List of `{ "x": <tileX>, "z": <tileZ>, "runs": [...] }` objects. |

Each `runs` array is a sequence of RLE triples `[count, alpha_u16, value_u16]` totaling `4096` cells per tile:

- `alpha_u16` (`0–65535`): blend weight over underlying terrain.
- `value_u16` (`0–65535`): target mask strength (`0` = deep ocean, `65535` = full land interior; or ocean carve intensity in `painted_ocean`).
- **Limits**: maximum `4096` non-empty tiles combined across `painted_map`, `painted_ocean`, and all `outline.mask` entries; maximum `32 MiB` per imported/exported JSON file.

### Custom Coast Profiles (`coast`, v4+)

Land entries (`island`, `outlined_island`, `archipelago`) accept an optional `coast` block:

```json
"coast": {
  "beach_width_blocks": 16,
  "shallow_ocean_width_blocks": 128
}
```

- Both widths are integers in blocks (`0–4096`).
- Inside an island's `shallow_ocean_width_blocks`, the island's coastal ocean climate takes precedence over overlapping ocean objects (`ocean` / `outlined_ocean`); ocean object climates apply beyond the shallow coastal shelf.

---

## 3. Procedural Entries & Mask Composition

### Entry Types

| Type | Key Fields | Notes |
| --- | --- | --- |
| `island` | `x`, `z`, `radius` (or `radius_x`/`radius_z`), `stretch_x`, `stretch_z`, `rotation`, `shape_power`, `roughness`, `shore_width`, `overlap`, `noise` | Procedural noisy island. |
| `archipelago` | Same as `island`, plus `count`, `spread`, `spacing`, `min_radius`, `max_radius`, `min_stretch`, `max_stretch`, `min_shape_power`, `max_shape_power` | Deterministic cluster of child islands. |
| `ocean` | `x`, `z`, `radius` (or `radius_x`/`radius_z`), `rotation`, `temperature`, `carve_land` | Procedural ocean cutout or ocean climate zone. |

### Evaluation Order

1. Combine procedural `island` and `archipelago` land masks (`max` union, or additive when `overlap: true`).
2. Apply `outlined_island` overlays and `painted_map` brush strokes.
3. Apply carving parametric `ocean` entries (`carve_land: true`), then `outlined_ocean` (`carve_land: true`) and `painted_ocean` layers.
4. Apply `CoastField` distance-based beach and shallow-ocean shaping for entries with `coast`.

---

## 4. Saved World Snapshots & Commands

When a WGE world is created or loaded for the first time, the effective preset and `generation_version` are pinned inside the save directory at:

```text
<world>/worldgen_editor/worldgen_editor.json
```

Editing files in `config/worldgen_editor/presets/` does **not** alter existing saved worlds or regenerate already-generated chunks.

| Command | Permission | Effect |
| --- | --- | --- |
| `/worldgen_editor status` | OP (`2`) | Prints effective enable state, active preset, generation version, entry count, and world-state status. |
| `/worldgen_editor enable` / `disable` | OP (`2`) | Toggles WGE generation for the current world (takes effect for new chunks after restart). |
| `/worldgen_editor preset <name>` | OP (`2`) | Switches the world's preset by filename (without `.json`) for future chunk generation after restart. |
| `/worldgen_editor reload` | OP (`2`) | Re-validates and pins the updated preset JSON into the current world (restart to apply to new chunks). |
| `/worldgen_editor migrate` | OP (`2`) | Migrates the pinned world snapshot generation version and saves it (restart to apply to new chunks). |
