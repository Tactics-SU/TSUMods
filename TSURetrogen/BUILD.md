# Build TSURetrogen from source

0.3.1: JDK 25; NeoForge .262 is a **compile pin**, not a runtime restriction. The mod accepts `[21.1.249,21.2)` on Minecraft 1.21.1; the persisted engine identifier remains unchanged.

[Русский](#русский) · [README](README.md)

You need the TSURetrogen source tree, a full **JDK 25** (`java` and `javac`), **Python 3.11+** (`tomllib`), and a clean, separate local NeoForge **21.1.262** dedicated installation for Minecraft **1.21.1**. Use a local POSIX filesystem that supports hard links for the build output; see the [runtime filesystem requirements](README.md#filesystem-and-privacy) before setting up a test world. A pre-existing world, client instance or modpack is not needed.

1. Download the [NeoForge 21.1.262 installer from NeoForged's Maven](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.262/neoforge-21.1.262-installer.jar). Run it from a new empty directory using JDK 25. Replace the three example paths; keep `NEO_SERVER` outside your source tree and away from any live server:

   ```sh
   export JAVA_HOME=/absolute/path/to/jdk-25
   export PATH="$JAVA_HOME/bin:$PATH"
   NEO_SERVER=/absolute/path/to/fresh-neoforge-server
   "$JAVA_HOME/bin/java" -version
   "$JAVA_HOME/bin/javac" -version
   python3 --version
   mkdir -p "$NEO_SERVER"
   (cd "$NEO_SERVER" && "$JAVA_HOME/bin/java" -jar /absolute/path/to/neoforge-21.1.262-installer.jar --installServer)
   ```

   The installer fetches and prepares the server libraries. The compile classpath needs its `libraries/net/neoforged/neoforge/21.1.262/` server and universal JARs, and the 1.21.1 SRG server JAR under `libraries/net/minecraft/server/`. Starting a Minecraft world is **not** part of the build. When you later do the Quick Start in a separate clean local installation, use NeoForge's generated `run.sh nogui` with Java 25 and launch from that installation's directory.
2. Obtain **`NuclearCraft-1.21.1-1.3.6.jar`** from the [NuclearCraft: Neoteric project files](https://www.curseforge.com/minecraft/mc-mods/nuclearcraft-neoteric/files) under its own terms. Put that exact file in `$NEO_SERVER/mods/` (create `mods/` if absent). Its adapter needs this **compile-time** input; TSURetrogen does not bundle it. For the vanilla Quick Start, use a separate runtime installation or remove the compile-time input from its `mods/` first. Do not copy any server, NeoForge or NuclearCraft binaries into the source distribution.
3. From the TSURetrogen source root (keep the same shell or set the paths again):

   ```sh
   python3 build.py "$JAVA_HOME" "$NEO_SERVER/libraries"
   ```

   The script compiles for Java 25, compiles and runs the Java checks with assertions, and prints the artifact path. For this beta the default output is `build/tsuretrogen-0.3.1.jar`; the version comes from `src/main/resources/META-INF/neoforge.mods.toml`. Use the printed artifact, not a stale JAR from `build/`. An existing different artifact of the same version is not overwritten; use `--output-dir /path/to/clean-output` to build separately.
4. Check the printed JAR with `"$JAVA_HOME/bin/jar" tf <path-to-printed-jar>` (substitute the actual path). It should contain TSURetrogen classes/resources, `META-INF/neoforge.mods.toml` and `LICENSE`, not tests, world data, QA receipts or dependency JARs. Passing the build checks does not prove a dedicated runtime test passed; use the [one-chunk smoke test](README.md#quick-start-one-chunk-vanilla-coal) on a fresh instance. Check bundled version/dependency metadata before installing. Do not ship source-export copies of private QA artifacts, raw logs, server configs or data from an existing world.

## Русский

Нужны исходники TSURetrogen, полный **JDK 25** (`java` и `javac`), **Python 3.11+** (`tomllib`) и чистая отдельная установка dedicated NeoForge **21.1.262** для Minecraft **1.21.1**. Для выходного JAR нужна локальная POSIX-ФС с жёсткими ссылками. Перед стендом проверьте [требования к ФС мира](README.ru.md#файловая-система-и-приватность). Существующий мир, клиентский профиль и модпак не требуются.

1. Загрузите [установщик NeoForge 21.1.262 из Maven NeoForged](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.262/neoforge-21.1.262-installer.jar). Подставьте три своих пути и выполните [блок установки из шага 1](#build-tsuretrogen-from-source): JDK 25, пустой `NEO_SERVER` вне исходников и путь к скачанному установщику. `--installServer` подготовит `libraries/` с серверными NeoForge и SRG-библиотеками Minecraft. Для сборки саму игру не запускайте. Для последующего быстрого старта в отдельной чистой установке используйте сгенерированный `run.sh nogui` с Java 25 из папки этой установки.
2. Возьмите **`NuclearCraft-1.21.1-1.3.6.jar`** из [файлов NuclearCraft: Neoteric](https://www.curseforge.com/minecraft/mc-mods/nuclearcraft-neoteric/files) по её условиям и положите под точным именем в `$NEO_SERVER/mods/` (создайте `mods/`, если отсутствует). Это зависимость **компиляции** адаптера, она не входит в выходной JAR. Для ванильной пробы возьмите отдельную установку или уберите компиляционный JAR из `mods/` стенда. Не включайте сторонние бинарники в экспорт исходников.
3. Из корня исходников (в той же оболочке или снова задайте пути):

   ```sh
   python3 build.py "$JAVA_HOME" "$NEO_SERVER/libraries"
   ```

   После компиляции и Java-проверок с assertions скрипт печатает путь к артефакту. Для этой беты по умолчанию это `build/tsuretrogen-0.3.1.jar`; версия берётся из `src/main/resources/META-INF/neoforge.mods.toml`. Не берите другой JAR из `build/`: несовпадающий артефакт с тем же номером не перезаписывается; для отдельной сборки задайте `--output-dir /path/to/clean-output`.
4. Проверьте содержимое через `"$JAVA_HOME/bin/jar" tf` с напечатанным путём. Внутри — классы и ресурсы TSURetrogen, `META-INF/neoforge.mods.toml`, `LICENSE`; не тесты, данные мира, квитанции или сторонние JAR. Проверки сборки не заменяют запуск dedicated; для него есть [быстрый старт на одном чанке](README.ru.md#быстрый-старт-один-чанк-ванильный-уголь). Не включайте во внешний архив приватные квитанции QA, сырые логи, конфиги сервера или данные действующего мира.
