# TSU Rails 0.3.0 — build from source / сборка

Minecraft 1.21.1, Java 25, NeoForge `[21.1.249,21.2)`, client and server. Install one TSURails JAR on both sides. Do not install TSURailBuffer alongside it. MineColonies is optional at runtime. Place a One-Way Rail while facing the intended direction of travel: the arrow points away from you.

Use a clean source tree, Python 3.11+ and JDK 25 (tested compiler: Temurin 25.0.5.1+2). The build uses a dedicated installation for its named libraries, not a private modpack. In a separate empty directory run the [NeoForge 21.1.262 installer](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.262/neoforge-21.1.262-installer.jar) with `java -jar neoforge-21.1.262-installer.jar --installServer`. No world or game launch is needed. Place `minecolonies-1.1.1420-1.21.1.jar` from [MineColonies files](https://www.curseforge.com/minecraft/mc-mods/minecolonies/files) in its `mods/` for compilation. The exact compile pins and SHA-256 checks in `build.py` are not runtime version gates. No dependency is bundled.

Для сборки используй отдельную установку сервера NeoForge .262 (команда выше), положи компиляционный MineColonies в `mods/` рядом с `libraries/`. Укажи каталог JDK 25, каталог библиотек и существующий рабочий каталог. Выполни из корня исходников мода:

```sh
export JAVA_HOME=/path/to/jdk-25
export LIBRARIES=/path/to/clean-neoforge/libraries
export WORK_DIR=/path/to/work
python3 tools/resources.py
python3 build.py "$LIBRARIES" "$JAVA_HOME/bin/javac" "$WORK_DIR"
"$JAVA_HOME/bin/javap" -verbose -classpath build/tsurails-0.3.0.jar su.tactics.tsurails.TSURails | grep 'major version: 69'
```

A different JAR at the same path will not be overwritten. Use a fresh copy for a changed candidate. To check routing, compile `test/RouteTest.java` against the built JAR and run `RouteTest` with both on the classpath. `test/ContractTest.java` and `test/ApiConsumer.java` also need the server library classpath; use `-proc:none` and run with `-ea`, passing the MineColonies JAR path to the contract test. The tests do not start a game.

Source selection: `src/main/`, `tools/resources.py`, the two PNG files in `tools/junction-step-curves/`, `build.py`, `LICENSE`, `README.md`, `BUILD.md`, `CHANGELOG.md` and the three Java tests above. No previous release artifacts, private fixtures, screenshots, game files or downloaded binaries are required for the build.
