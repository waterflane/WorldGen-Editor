# Compatibility on Minecraft 1.20.1

This branch targets **Forge 47.4.20**, the tested loader version, and Java 17 or newer. The table lists the versions used in the compatibility checks.

| Project | Tested version |
| --- | --- |
| Biomes O' Plenty | `19.0.0.96` |
| TerraBlender | `3.0.1.11` |
| GlitchCore | `0.0.1.1` |
| Terralith | `2.5.4` |
| Tectonic | `3.0.17` |
| Lithostitched | `1.4.12-forge-20.1` |

The recorded matrix includes each of TerraBlender, Biomes O' Plenty, Terralith and Tectonic with its required dependencies, as well as Terralith + Tectonic, Biomes O' Plenty + Terralith, Biomes O' Plenty + Tectonic, and the full set. See the [dependency lock](../tools/compatibility-lock.json), [world checks](../tools/compatibility-results.json), and [preview comparisons](../tools/modded-preview-verification.json).

## Exact preview

The preview samples biome IDs at block coordinates and base terrain heights for the selected Minecraft version, seed and WGE preset. Base heights come from the noise generator before Minecraft applies structures, carvers or decoration. The verified modded comparisons cover the default Overworld preset (`minecraft:normal`) and the resource fingerprints in the report. The standalone Minecraft + WGE profile remains available.

The modded runtime accepts WGE generation versions 3–5. An imported modpack is unverified unless its resource fingerprint matches a recorded comparison. Alternate world presets are displayed as unverified.
