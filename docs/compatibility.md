# Compatibility on Minecraft 1.21.1

This branch targets **NeoForge 21.1.230–21.1.x** and Java 21 or newer. The table lists the versions used in the compatibility checks.

| Project | Tested version |
| --- | --- |
| Biomes O' Plenty | `21.1.0.14` |
| GlitchCore | `2.1.0.2` |
| TerraBlender | `4.1.0.8` |
| Terralith | `2.6.2` |
| Tectonic | `3.0.28-neoforge-21.1` |
| Lithostitched | `1.8.1-neoforge-21.1` |
| Apollib | `1.2.0-neoforge-21.1` |
| JSON5 Java | `3.0.0` |

The recorded matrix includes each of TerraBlender, Biomes O' Plenty, Terralith and Tectonic with its required dependencies, as well as Terralith + Tectonic, Biomes O' Plenty + Terralith, Biomes O' Plenty + Tectonic, and the full set. See the [dependency lock](../tools/compatibility-lock.json), [world checks](../tools/compatibility-results.json), and [preview comparisons](../tools/modded-preview-verification.json).

## Exact preview

The preview samples biome IDs at block coordinates and base terrain heights for the selected Minecraft version, seed and WGE preset. Base heights come from the noise generator before Minecraft applies structures, carvers or decoration. The verified modded comparisons cover the default Overworld preset (`minecraft:normal`) and the resource fingerprints in the report. The standalone Minecraft + WGE profile remains available.

The modded runtime accepts WGE generation versions 3–5. An imported modpack is unverified unless its resource fingerprint matches a recorded comparison. Alternate world presets are displayed as unverified.
