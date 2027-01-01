# Reproduce the build / Сборка

Use a complete checkout of TSUMods with LF line endings on Linux or WSL. Run from `TSUResearch/`. Python 3.11+, Pillow, JDK 25 on PATH. The script runs offline; no private pack, profile or world is needed. The reference build uses Temurin 25.0.5.1+2, Pillow 13.0.0 and zlib 1.3.1. JAR and PNG bytes may differ with other tool versions.

1. Prepare Minecraft 1.21.1 + NeoForge **21.1.262** in a clean Prism installation. Finish loader installation first. Use its `libraries` directory, including the generated client and SRG files. Only [these libraries](../tools/neoforge-21.1.262.sha256) are used. MixinExtras is taken from the verified NeoForge universal JAR.
2. Prepare a separate directory for the eight files listed in [dependencies.sha256](dependencies.sha256). The first four are compile inputs, not bundled dependencies:
   - [FTB Chunks 2101.1.24](https://edge.forgecdn.net/files/9594/476/ftb-chunks-neoforge-2101.1.24.jar)
   - [FTB Library 2101.1.40](https://edge.forgecdn.net/files/9650/381/ftb-library-neoforge-2101.1.40.jar)
   - [FTB Teams 2101.1.11](https://edge.forgecdn.net/files/8724/782/ftb-teams-neoforge-2101.1.11.jar)
   - [Modern Industrialization 2.5.13](https://cdn.modrinth.com/data/Gov5Dboq/versions/MGepoMKK/Modern-Industrialization-2.5.13.jar)
3. Build the four TSU inputs from this checkout:
   - [TSUMultiblocks 0.7.0](../TSUMultiblocks/BUILD.md) uses NeoForge **21.1.269** for its own build. Keep its libraries separate. Use the library, not the example.
   - [TSUCreative 0.1.0](../TSUCreative/README.md) and [Pickup API v1](../TSUUniversalWrench/build_sdk.py) use **21.1.262**. Run `python3 -B build.py "$LIBS"` in TSUCreative and `python3 -B build_sdk.py "$LIBS"` in TSUUniversalWrench. The historical compile-only SDK targets Java 21; use JDK 25 to build it. Do not install the SDK in game.
   - [TSUEngineering 0.8.0](../TSUEngineering/BUILD.md) needs the previous inputs and its own dependency directory (different FTB versions). Reference checkout for the four TSU projects: [87cc51b](https://github.com/Tactics-SU/TSUMods/tree/87cc51b020bc47ee85a45b4d17fc144b52546afe). Copy the four resulting files from their build directories alongside the four third-party files. Only TSUCreative is embedded (JarJar).
4. With `LIBS` set to the absolute path of the **.262** library tree and `DEPS` to the eight files' directory, run:

```sh
java -version
javac -version
python3 -B build.py "$LIBS" "$DEPS"
```

Для сборки нужен весь репозиторий. Подготовь каталоги выше, укажи пути к библиотекам и зависимостям. При несовпадении SHA проверь версию, загрузчик и источник, не подменяй контрольную сумму. Сборочные пины не меняют требования к версиям в игре.

Expected: CreativeTest, CoreTest, PaymentTest and resource checks pass. The unreachable `test:a` warning is intentional. The payment test uses a separate JVM with test stacks and the actual demo price. Neither doubles nor tests are shipped. This is not a Minecraft run.

Reference SHA-256 (из каталога `build/`):

```text
19592bdb75605fd6d07ad8e7b5b193ac348e5633d9c6c89286e8ad52ef392f8f  tsuresearch-0.7.0.jar
a622bd3326f8263446da48c8f15c519a86134da5d299e82ed251f76f65209426  tsuresearch-mechanical-demo.zip
```

[Try the demo in a test world](README.md#try-it--пример).
