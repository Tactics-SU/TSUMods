# Build / Сборка

Run in the TSUGeology directory of a clean [TSUMods](https://github.com/Tactics-SU/TSUMods) checkout with LF line endings. Use Linux or WSL, Bash, GNU coreutils, JDK 25 (reference Temurin 25.0.5.1+2) on PATH. The recipes do not download anything.

## Survey 0.23.0 / DEEP

Run `bash build-survey.sh` for the standalone JAR and synthetic smoke tests. `TRIALS=40 bash build-survey.sh` also runs both [strategy benchmarks](SURVEY.md). Requires JDK 25 only, no game or network access. Launch with `java -jar build/survey/Survey-0.23.0.jar 42`.

## Industrial 0.14.0 / Только симулятор

```sh
java -version
javac -version
bash build.sh
java -jar build/TSUGeology-Industrial-0.14.0.jar
```

The build runs headless checks including shape, depth, signals and drilling, then compares synthetic blind-search and drill reports by SHA-256. The last command requires a display. No other projects, previous binaries or saved games required. `tests/industrial/debug.properties` preserves the 0.14.0 resource before the game-only quarry flag. Expected JAR SHA-256 `abca607ecf15c1d9441675d4ea16fd245e2a078d3e046f7f39ab717d97285723` on the reference toolchain. Для сборки симулятора нужен только JDK и утилиты оболочки, Minecraft не требуется. Запуск GUI — последняя команда.

## Mod / Мод

Also install Python 3.11+ and use [Prism Launcher](https://prismlauncher.org/) to prepare Minecraft 1.21.1 libraries for both NeoForge **21.1.269** (mod and Multiblocks) and **21.1.262** (Creative). Use a short path to fresh libraries, including generated client, universal and Minecraft SRG JARs, not an instance directory. Put [Jade](https://modrinth.com/mod/jade/versions) `Jade-1.21.1-NeoForge-15.10.6.jar` and [EMI](https://modrinth.com/mod/emi/versions) `emi-1.1.24+1.21.1+neoforge.jar` in a separate directory. These are build inputs, not required at runtime. See [TSUCreative](../TSUCreative/README.md) and [TSUMultiblocks](../TSUMultiblocks/BUILD.md). No private pack or launcher profile required.

Из каталога TSUGeology в клоне TSUMods укажи абсолютные пути к библиотекам и двум JAR. Для сборки нужны обе версии NeoForge, не два загрузчика в одном игровом экземпляре. Собирай зависимости из того же коммита, не копируй все JAR из их build в игру.

```sh
LIBS=/absolute/path/to/PrismLauncher/libraries
API=/absolute/path/to/api-jars
python3 -B ../TSUCreative/build.py "$LIBS"
python3 -B ../TSUMultiblocks/build.py "$LIBS" --mods "$API"
python3 -B mod/build.py "$LIBS" --mods "$API"
```

Include the loader's Sponge Mixin library (`net/fabricmc/sponge-mixin`) with the Prism libraries. `DeepChecks` tests independent layout queries, a split lens, map codec and the lower bound. `tests/anchor` is an optional separate server probe, never shipped in the mod. The script verifies the two TSU dependency hashes and Jade, compiles Java 25 bytecode, embeds TSUCreative 0.1.0 via JarJar and tests the packaged classes. Expect `DebugChecks PASS` for both modes, `TraceChecks PASS`, `ExcavationClient PASS` and a SHA-256 for `build/tsugeology-0.22.0-alpha.2.jar`. Use that JAR and `../TSUMultiblocks/build/tsumultiblocks-0.7.0.jar` on both sides. No consumer/test JARs. This is not an in-game test.

For local operator QA only, pass `-Dtsugeology.qaPlayer=ExampleOperator` to the server JVM (client JVM for single player), replacing the example name. This opts one existing level-2 operator into diagnostics in the Overworld, without granting permissions. Omit the option for normal play. Автовключение выключено по умолчанию. Обычная команда `/tsugeo debug` сохранена. Отдельные журналы `field` и `quarry` в `config/tsugeology/debug.properties` по умолчанию выключены.
