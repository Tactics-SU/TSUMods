# Build and tests / Сборка и тесты

Linux or WSL, Python 3.11+, JDK 25 on PATH. The build is offline: prepare both input directories first. No private modpack, account data, game saves or other local source trees are read.

1. Prepare a clean [Prism Launcher](https://prismlauncher.org/) installation of Minecraft 1.21.1 with NeoForge **21.1.262**. Finish loader setup to generate the named and SRG client JARs. Use the launcher’s **libraries** directory, not the instance. Only the files in [the library manifest](neoforge-21.1.262.sha256) are used. If an ASM module is missing, use the matching 9.10.1 artifact from [Maven Central](https://repo.maven.apache.org/maven2/org/ow2/asm/) at the listed relative path.
2. In a separate directory put the exact four inputs in [dependencies.sha256](dependencies.sha256):
   - [MineColonies 1.1.1420](https://www.curseforge.com/minecraft/mc-mods/minecolonies/files/9624268)
   - [Structurize 1.0.839](https://www.curseforge.com/minecraft/mc-mods/structurize/files/9556249)
   - [BlockUI 1.0.209](https://www.curseforge.com/minecraft/mc-mods/blockui/files/7541336)
   - [TSUGeology 0.21.2](https://github.com/Tactics-SU/TSUMods/blob/6a248205a77a4d69817f63ceb3982e55243d2286/TSUGeology/BUILD.md#mod--мод): follow the mod section in a separate checkout of that commit, including TSUCreative and TSUMultiblocks. This step also needs NeoForge **21.1.269**, Jade and EMI. Copy only `tsugeology-0.21.2.jar` into the input directory. No simulator is needed.
3. Run from this directory. The two paths can be relative. The build verifies SHA-256 before compilation. These are build pins, not additional runtime restrictions.

Для сборки нужны две папки: библиотеки чистого клиента с указанным NeoForge и четыре JAR из списка выше. Скрипт проверяет контрольные суммы, компилирует мод и запускает тесты без игры.

```sh
java -version
javac -version
python3 -B build.py /path/to/libraries /path/to/dependencies
```

Expect grid, priority, NBT v1/v2 and Excavation API checks, Mixin transformations on CLIENT and SERVER, bonus configuration, document replacement and module reload. Success prints the SHA-256 and path to `build/tsugeologycolonies-0.2.1.jar`. Tests use synthetic inputs; they do not exercise player permissions, live AI, multiplayer or mining balance.
