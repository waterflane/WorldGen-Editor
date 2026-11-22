# Contributing to WorldGen Editor

## How generation works

WGE reads and validates a named JSON preset when a WGE world is selected. On first load it pins the effective configuration and generation version in the save. The server binds that snapshot and the world seed to a generation context before noise and biome sampling. This keeps background chunk generation consistent during a session.

[Common code](../common/) parses [presets](../JSON_GUIDE.md), evaluates procedural and painted island masks, and applies coast and biome rules. The [Forge module](../forge/) connects the shared rules to Minecraft's registry, generator and world lifecycle. Modern WGE presets compose with the loaded noise settings and biome source. Loader-specific integration hooks live in the loader module.

The [Java preview engine](../preview-engine/) uses the same WGE rules with the selected Minecraft runtime to sample biome IDs and base heights. The companion browser editor handles painting and map rendering. See [compatibility](compatibility.md) for what the comparison covers.

## Build and test

Use a JDK compatible with Forge for this checkout. The mod targets Java 17. On Windows, run the Gradle wrapper from the repository root.

```powershell
.\gradlew.bat check
.\gradlew.bat releaseJars
```

`check` runs the shared configuration, mask and preview checks. `releaseJars` also builds the loader-ready JAR under `release/`. For world generation changes, compare an isolated game world with the exact preview using the same preset, seed and loader.

The native verifier, `tools/verify_forge_compatibility.py`, runs against a remapped Forge JAR and an isolated server. Set `WGE_JAVA17`, install the Forge 47.4.20 server under `build/forge-release-smoke`, and run `.\gradlew.bat :forge:remapCompatibilityVerificationJar`. Prepare the locked mod dependencies with `python tools/prepare_compatibility.py` and use the verifier's `--help` for profile and preview options.

For test installations, pass the game instance directory as `-Profile` to `tools/deploy-test-build.ps1` or set `WGE_TEST_PROFILE` locally. The script backs up the previous WGE JAR. The build itself can run without an installed game profile.

## Work with the preview

Keep the [companion preview](https://github.com/waterflane/WorldGen-Editor-Preview) beside a NeoForge checkout named `WorldGen Editor`. Run `start-preview.ps1 -Prepare` in the preview checkout. To prepare Forge as well, pass `-ForgeRoot` with the Forge checkout and `-Java17Home` with its JDK. Use the terminal's printed URL and choose the matching Minecraft version in the editor.
