# Build / Сборка

Use a full TSUMods checkout with LF line endings. Run commands in TSUEngineering.
Linux/WSL, Temurin JDK 25.0.5.1+2, Python 3.11+ and Pillow 13.0.0.
No running game, private modpack, saved world or account files are used.

1. Prepare a clean [Prism](https://prismlauncher.org/) installation of Minecraft
   1.21.1 and NeoForge **21.1.262**. Complete loader installation to generate
   client, universal and SRG client JARs. The build reads only the libraries
   in [the pinned manifest](../tools/neoforge-21.1.262.sha256) via
   [neo262.py](../tools/neo262.py).
2. Put the nine inputs in [dependencies.sha256](dependencies.sha256) in a
   separate directory, not in the repository. Use the exact names and hashes.
   The FTB links below point directly to JARs on ForgeCDN.
   For Minecraft 1.21.1 NeoForge download [Create](https://modrinth.com/mod/create/version/UjX6dr61)
   6.0.10 (including nested libraries), [Jade](https://modrinth.com/mod/jade/version/eYz2YBGT)
   15.10.6, [Architectury](https://modrinth.com/mod/architectury-api/version/xGfBrBzj)
   13.0.12 and FTB [Chunks](https://edge.forgecdn.net/files/10122/163/ftb-chunks-neoforge-2101.1.25.jar)
   2101.1.25, [Library](https://edge.forgecdn.net/files/10116/940/ftb-library-neoforge-2101.1.41.jar)
   2101.1.41 and [Teams](https://edge.forgecdn.net/files/9434/81/ftb-teams-neoforge-2101.1.12.jar)
   2101.1.12. Optional integrations still require compile-time dependencies.
3. Build [TSUCreative 0.1.0](../TSUCreative/README.md) and
   [TSUMultiblocks 0.7.0](../TSUMultiblocks/BUILD.md) and copy their main
   JARs only. Reference checkout for both: `8af3efeec41d99412cc267fa47a34e0ee4aca765`.
   Multiblocks uses **21.1.269** for its own build, not for this one.
4. From the TSUMods checkout, enter `TSUUniversalWrench` and run
   `python3 -B build_sdk.py /path/to/PrismLauncher/libraries` with the same
   JDK and 21.1.262 libraries. Copy only
   `build/tsuwrench-pickup-api-v1-0.5.1-plain-drop-local.jar` into the
   dependencies directory. This SDK is compile-only, not a runtime mod.
   [SDK source](https://github.com/Tactics-SU/TSUMods/tree/c62924c4254928491f67b133ec323b8f64fed2ca/TSUUniversalWrench)
   reproduces an older --release 21 input with JDK 25; Engineering itself
   targets Java 25 (class file major 69).

```sh
export JAVA_HOME=/path/to/jdk-25
export PATH="$JAVA_HOME/bin:$PATH"
python3 -B build.py /path/to/PrismLauncher/libraries /path/to/dependencies
```

The script verifies input hashes and builds with --release 25. It checks metadata,
bytecode, JSON and the embedded library. Expected: Versions, LegacyConsumer,
CenterTest, CreativeCheck and FixedPatternTest PASS, then SHA-256 for
`build/tsuengineering-0.8.0.jar`. Reference: `3c8b9b2ec310ae238a7229fea3ff23ea83cacd7f3110d72c2bb998fc5f332c37`.
LegacyConsumer checks source compatibility against this build, not an old binary.
The separate CenterConsumer example must compile against the JAR. No in-game
tests run. Optional: `python3 -B art.py` regenerates the four base PNGs.

Для сборки нужны JDK 25, Python с Pillow, библиотеки загрузчика и девять файлов
по списку SHA выше. Запусти команду из каталога мода. Если хеш не совпал,
проверь версию и загрузчик, не отключай проверку. В игру ставь только основной
JAR с обязательными зависимостями из [README](README.md), не весь каталог входов.
