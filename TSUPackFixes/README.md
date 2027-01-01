# TSU Pack Fixes 0.2.15

Minecraft 1.21.1, Java 25, NeoForge, BOTH. Replace the previous `tsufixes` on client and server. Never install alongside `ifcursefix`. NuclearCraft and Nuclear Radiation are optional; the NC mixin config is enabled only with both present. The minimum versions when installed remain 1.3.6 and 1.0.22. No world or user config migration.

The mod integrates the existing Creating Space oxygen and sleep fixes, EXMI PneumaticCraft recipes, Industrial Foregoing Enchantment Extractor (credit: Dima, IF Curse Fix 1.0.1, MIT), NuclearCraft processors, fluid transfer and gas scrubber, Malum framebuffer sizing and Reliquary XP transfers. NC dismantling remains owned by TSU Wrench (`META-INF/tsu/nc-dismantle-owner`). With a fluid container on the cursor, left/right click takes/pours up to one bucket; Shift transfers the maximum. Ctrl+Shift+left click with a Mekanism Gauge Dropper destroys the selected tank contents.

## Changes

- [0.2.15](CHANGELOG.md): optional NC integration and client-only Copycats → EMI fix. The bytecode gate checks the original registration/refresh pattern and the EMI APIs, not version strings. Only disabled creative entries get a removal filter. Changes during an EMI rebuild are checked after it completes. No changes to EMI, Copycats, JEI or recipes.

## Retained from 0.2.14

- Build all sources with JDK 25; no legacy tsufixes binaries or other TSU build outputs. NeoForge floor 21.1.249, no new ceiling. The 21.1.262 compilation pin does not restrict loading. Only 1.21.1 is targeted. The Mixin compatibility level JAVA_21 is the existing transformer setting, not the javac target.
- Optional BOTH order for [Create #8825](https://github.com/Creators-of-Create/Create/issues/8825): Create → TSU Pack Fixes → Create Deco and Railways. No ordering between the addons. No new Mixin or FML override; the constructor logs `TSU Pack Fixes initializing` for diagnostics.
- License for this version: [MITNC-1.0](LICENSE), SPDX `LicenseRef-MITNC-1.0`. Previous MIT releases retain [their notice](LICENSE-MIT). The extractor integration implements the behavior of Dima’s fix; the separate mod is not bundled.

## Offline build

Use [Prism Launcher](https://prismlauncher.org/) to prepare Minecraft 1.21.1 with NeoForge 21.1.262. Set LIBRARIES to its libraries directory, MODS to a separate directory with the following inputs, and SCRATCH to an empty working directory. Use the filenames in [deps.sha256](deps.sha256), not the names of the downloads if they differ.

- [Mekanism](https://modrinth.com/mod/Ce6I4WUE/version/5KzzycBT), [NuclearCraft](https://modrinth.com/mod/Qvd8pl5G/version/f8qtsbMT), [Nuclear Radiation](https://modrinth.com/mod/mSYf8LRC/version/DonrNIve), [AE2](https://modrinth.com/mod/XxWD5pD3/version/7Ac6mXbf)
- [Architectury](https://modrinth.com/mod/lhGA9TYQ/version/1IiqEQGl), [EMI](https://modrinth.com/mod/fRiHVvU7/version/5sIPA1To), [Copycats](https://modrinth.com/mod/UT2M39wf/version/zLlVJXf0), [Create](https://modrinth.com/mod/LNytGWDc/version/UjX6dr61)
- [FTB Chunks](https://www.curseforge.com/minecraft/mc-mods/ftb-chunks-forge/files/9594476), [FTB Library](https://www.curseforge.com/minecraft/mc-mods/ftb-library-forge/files/9650381), [FTB Teams](https://www.curseforge.com/minecraft/mc-mods/ftb-teams-forge/files/8724782), [Reliquary](https://www.curseforge.com/minecraft/mc-mods/reliquary-reincarnations/files/8661878)
- [Lodestone](https://modrinth.com/mod/bN3xUWdo/version/CohX6yP1), [Malum](https://modrinth.com/mod/jgzwYsAN/version/BIbVs1fo), [EXMI](https://modrinth.com/mod/bpRHnWUb/version/bxgGyUjY), [PneumaticCraft](https://modrinth.com/mod/ncAcdgk7/version/C6xCLJPt)

Python 3.11+, Temurin 25.0.5.1+2 on PATH (`java`, `javac`). Supply the NeoForge 21.1.262 installed client libraries for MC 1.21.1 (including patched client, SRG, extra and universal), dependency JARs and an existing writable scratch directory. Exact filenames and hashes, including test dependencies, are in `deps.sha256`. The two input directories are searched recursively; only matching files enter the classpath. No downloads or game launch. On Linux:

```sh
python3 -B build.py "$LIBRARIES" "$MODS" "$SCRATCH" --test
javap -verbose -classpath build/tsufixes-0.2.15.jar su.tactics.tsufixes.TsuFixes | grep major
```

Copycats 3.0.11 and Create 6.0.10 (including nested Registrate) are pinned build inputs, not required runtime mods. Tests exercise Copycats bytecode and a simulated EMI lifecycle, startup of the mod entry point without NC/NR, NC storage, menus, transfer and Mixin transformation, EXMI bytecode gates, version ranges, optional Malum and Reliquary transformations. `test/` is not packaged. A differing existing output is rejected. Compare builds from clean directories with the same JDK and Python/zlib. Public distribution of the input JARs is not part of this project.
