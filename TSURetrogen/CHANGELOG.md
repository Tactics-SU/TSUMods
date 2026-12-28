# Changelog

[README](README.md) · [Русский README](README.ru.md)

## 0.3.1 (source snapshot)

- Requires Java 25. NeoForge 21.1.262 is the build target; metadata allows `[21.1.249,21.2)`. This is not a test result for every loader version.

## 0.3.0 Public Beta

- Public, synchronous Java integration for server mods: `NORMAL` uses ordinary retrogen admission and rule history; opt-in `RESTORE` is restricted to previously applied rules. It is not a generic world rollback. No player command, no bypass flags. See the [API overview](README.md#java-api) and [Java example](examples/RestoreOnServerAction.java) before connecting a gameplay trigger.
- Read-only `doctor` and `explain <chunkX> <chunkZ>` for the selected dimension. A missing historical index blocks `all`, not local previews. `explain` separates scope, saved exclusions, rule history and live protections without loading chunks or treating unknown checks as permission.
- Compact job status shows completed, excluded and remaining chunks, and warns when a pause is not recorded on disk. Existing `statusDetailed` remains available.
- Public operator docs in English and Russian, a clean-source build guide, and a single-chunk vanilla coal fixture independent of any modpack. The inspected area and the exact placed feature must still be approved explicitly.
- Platform remains Minecraft 1.21.1 / NeoForge 21.1.262 / Java 21. Keep the existing policy, ledger and job state when migrating; review the [recovery and migration notes](README.md#recovery-and-migration) before opening a copied world or downgrading.

## 0.2.11

- A durably paused historical `all` job can preview and confirm exclusions by chunk coordinates or region names. The same UUID and completed progress are kept. Exclusions are persisted separately and affect only that job. Once applied, this job state must not be opened with 0.2.10.

## 0.2.10

- Clean shutdown may authorize one restart continuation of the same active `all` or `area` job. Manual pause stays paused; a crash without a valid checkpoint does not silently authorize work.

## 0.2.9 and earlier 0.2 releases

- **0.2.9:** brief operator output by default, `statusDetailed` for troubleshooting and `-Dtsuretrogen.debug=true` for verbose command details.
- **0.2.7–0.2.8:** dimension-qualified operations, command/help improvements, and site protection options appropriate to available integrations.
- **0.2.6:** loaded-area jobs and operator-facing chunk/snapshot workflows; local operations do not require a historical backup.
- **0.2.5:** grouped rules and configurable existing-ore checks.
- **0.2.4:** opt-in private TSV of confirmed block changes.
- **0.2.1–0.2.3:** specific claim exceptions, preview-bound protection flags, and structure/Waystones/FTB Chunks protection controls.
- **0.2.0:** historical bulk jobs follow loaded chunks; ordinary processing tracks per-rule outcomes and has a narrowly scoped manual `--force-existing` option.
