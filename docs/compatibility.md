# Compatibility on Minecraft 1.20.1 (Forge)

This branch targets **Forge 47.4.20** and **Java 17 or newer**.

## Tested Worldgen Mods

The following mods and combinations have been verified against WGE world generation (`generation_version` 3–5) and the exact Java preview:

| Mod / Dependency | Tested Version |
| --- | --- |
| Biomes O' Plenty | `19.0.0.96` |
| TerraBlender | `3.0.1.11` |
| GlitchCore | `0.0.1.1` |
| Terralith | `2.5.4` |
| Tectonic | `3.0.17` |
| Lithostitched | `1.4.12-forge-20.1` |

### Verified Mod Combinations

- TerraBlender (standalone)
- Biomes O' Plenty (with GlitchCore + TerraBlender)
- Terralith (with Lithostitched)
- Tectonic (with Lithostitched)
- Terralith + Tectonic ("Terratonic")
- Biomes O' Plenty + Terralith
- Biomes O' Plenty + Tectonic
- Full combined stack (Biomes O' Plenty + Terralith + Tectonic + TerraBlender + Lithostitched)

## Exact Preview Notes

- **Minecraft 1.20.1 · Forge** runs as a native `forge-1.20.1` runtime target in the companion previewer (`Minecraft + WGE` mode).
- Live arbitrary modpack folder import in the previewer UI is currently exclusive to the `1.21.1 · NeoForge` runtime.
- Both `1.21.1` and `1.20.1` share identical `generation_version: 5` preset and `.wge.json` map formats.
