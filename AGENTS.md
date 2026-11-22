# Local development preferences

- Work on the development branch. Use small local English commits when requested. Keep changes local.
- Keep project code, UI text and documentation in English.
- Keep the release version at **0.4.0-b1** unless the maintainer requests a change.
- Deploy checked test builds with `tools/deploy-test-build.ps1` using the maintainer's configured game instance. Back up the previous WGE JAR and preserve other mods and saves.
- Preserve existing edits, including tracked `common/bin/` changes. Stage explicit source paths and exclude generated IDE files.
- Keep formats compatible with the [companion preview](https://github.com/waterflane/WorldGen-Editor-Preview) and commit separately in each repository when requested.
