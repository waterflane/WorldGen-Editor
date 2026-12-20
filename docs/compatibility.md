# Compatibility on Minecraft 1.21.1 (NeoForge)

This branch targets **NeoForge 21.1.230–21.1.x** and **Java 21 or newer**.

## Tested Worldgen Mods

The following mods and combinations have been verified against WGE world generation (`generation_version` 3–5) and the exact Java preview:

| Mod / Dependency | Tested Version |
| --- | --- |
| Biomes O' Plenty | `21.1.0.14` |
| GlitchCore | `2.1.0.2` |
| TerraBlender | `4.1.0.8` |
| Terralith | `2.6.2` |
| Tectonic | `3.0.28-neoforge-21.1` |
| Lithostitched | `1.8.1-neoforge-21.1` |
| Apollib | `1.2.0-neoforge-21.1` |
| JSON5 Java | `3.0.0` |

### Verified Mod Combinations

- TerraBlender (standalone)
- Biomes O' Plenty (with GlitchCore + TerraBlender)
- Terralith (with Lithostitched)
- Tectonic (with Lithostitched + Apollib)
- Terralith + Tectonic ("Terratonic")
- Biomes O' Plenty + Terralith
- Biomes O' Plenty + Tectonic
- Full combined stack (Biomes O' Plenty + Terralith + Tectonic + TerraBlender + Lithostitched)

## Exact Java Preview & Modpack Import

- **Surface height (`Y`) & relief shading**: the preview samples exact base terrain heights and biome IDs from the same Java generator core used by the mod (before structures, carvers, and decoration).
- **Modpack / `mods` folder import (1.21.1 NeoForge)**: click **Import modpack / mods folder** in the companion editor to select either a full instance folder (with `mods/`, `config/`, `datapacks/`, etc.), its `mods/` directory, or a standalone folder of `.jar` files. Client-only UI/rendering mods are excluded automatically into an isolated snapshot without modifying your original instance.
- **Verification scope**: verified comparisons cover the default Overworld preset (`minecraft:normal`). Custom imported modpacks or alternate `world_preset` selections display as `Unverified modpack` while still rendering real modded biomes and heights.
